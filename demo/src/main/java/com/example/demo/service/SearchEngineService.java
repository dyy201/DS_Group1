package com.example.demo.service;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.LinkedHashMap;
import com.example.demo.service.TavilySearchService.Hit;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.example.demo.model.Keywords;
import com.example.demo.model.WebPage;
import com.example.demo.model.WebTree;

@Service
public class SearchEngineService {

    @Autowired
    private TavilySearchService tavilySearchService;

        public List<WebTree> searchAndRank(String searchKeyword) {
        String rawQuery = searchKeyword == null ? "" : searchKeyword.trim();
        if (rawQuery.isEmpty()) {
            return new ArrayList<>();
        }

        ArrayList<Keywords> keywords = initDefaultKeywords();
        keywords.add(new Keywords(rawQuery, 200.0));

        // 第一輪
        System.out.println("====== 第一輪分析開始 (Stage 3 Initial Search) ======");
        List<WebTree> firstRound = runStage3Analysis(rawQuery, keywords);
        List<WebTree> firstRanked = filterAndSort(firstRound, rawQuery);
        if (firstRanked.isEmpty()) {
            return firstRanked;
        }

        // Stage 4 萃取相關關鍵字
        System.out.println("====== Stage 4 開始萃取相關關鍵字 (Derive Relative Keywords) ======");
        List<Keywords> relativeKeywords = deriveRelativeKeywords(firstRanked, keywords);
        if (relativeKeywords.isEmpty()) {
            System.out.println("未發現額外高頻關鍵字，直接回傳第一輪結果");
            return firstRanked;
        }

        keywords.addAll(relativeKeywords);
        String expandedQuery = rawQuery + " " + relativeKeywords.get(0).name;
        if (relativeKeywords.size() >= 2) {
            expandedQuery += " " + relativeKeywords.get(1).name;
        }

        // 第二輪
        System.out.println("====== 第二輪迭代分析開始 (Stage 4 Iterative Stage 3) ======");
        List<WebTree> secondRound = runStage3Analysis(expandedQuery, keywords);

        // 第 5 點：兩輪結果合併，用 URL 去重（第一輪優先保留）
        Map<String, WebTree> merged = new LinkedHashMap<>();
        for (WebTree t : firstRound) merged.putIfAbsent(t.root.webPage.url, t);
        for (WebTree t : secondRound) merged.putIfAbsent(t.root.webPage.url, t);

        // 用最終的關鍵字表重新計分（網頁內容已經快取在 WordCounter，不會重新連線）
        List<WebTree> all = new ArrayList<>();
        for (WebTree t : merged.values()) {
            try {
                t.setPostOrderScore(keywords);
                all.add(t);
            } catch (Exception e) {
                System.err.println("重新計分失敗 (" + t.root.webPage.url + ") - " + e.getMessage());
            }
        }

        List<WebTree> finalTrees = filterAndSort(all, rawQuery);
        printFinalResults(finalTrees);
        return finalTrees;
    }

    // Stage 3：搜尋 -> 建樹 -> 計分。這裡不過濾，回傳全部，由 filterAndSort 統一篩選
    private List<WebTree> runStage3Analysis(String queryBase, ArrayList<Keywords> keywords) {
        List<WebTree> trees = new ArrayList<>();
        try {
            String concertQuery = queryBase + " 演唱會 售票 2026 2027";
            System.out.println("送出搜尋 -> " + concertQuery);

            // 第 3 點：改用 searchWithSnippets，抓不到網頁時才有摘要可以評分
            List<Hit> hits = tavilySearchService.searchWithSnippets(concertQuery);
            System.out.println("Tavily 搜尋到 " + hits.size() + " 個網站");

            for (Hit hit : hits) {
                try {
                    WebTree tree = new WebTree(new WebPage(hit.url, hit.title, hit.snippet));
                    tree.buildTree(1, 3, keywords);   // 深度 1、最多 3 個相關子頁
                    tree.setPostOrderScore(keywords);
                    trees.add(tree);
                } catch (Exception siteEx) {
                    System.err.println("分析單一網站失敗 (" + hit.url + ") - " + siteEx.getMessage());
                }
            }
        } catch (Exception e) {
            System.err.println("Stage 3 執行過程發生錯誤 - " + e.getMessage());
        }
        return trees;
    }

    // 第 1 點：取代原本固定的 > 50 門檻 —— 必須提到歌手，而且分數大於 0
    private List<WebTree> filterAndSort(List<WebTree> trees, String artist) {
        List<WebTree> result = new ArrayList<>();
        for (WebTree tree : trees) {
            if (mentionsArtist(tree, artist) && tree.getFinalSiteScore() > 0) {
                result.add(tree);
            }
        }
        result.sort((a, b) -> Double.compare(b.getFinalSiteScore(), a.getFinalSiteScore()));
        return result;
    }

    // 標題或內容要包含使用者輸入的每一個詞（例如「aespa 台北」兩個詞都要有）
    private boolean mentionsArtist(WebTree tree, String artist) {
        WebPage page = tree.root.webPage;
        String text = ((page.name == null ? "" : page.name) + " " + page.content).toLowerCase();
        for (String token : artist.toLowerCase().split("\\s+")) {
            if (!token.isEmpty() && !text.contains(token)) {
                return false;
            }
        }
        return true;
    }

    // Stage 4 關鍵字萃取器（直接過濾重疊詞、無輔助方法、自動遞補找滿 3 個）
    private List<Keywords> deriveRelativeKeywords(List<WebTree> topTrees, List<Keywords> existingKeywords) {
        Map<String, Integer> wordFreq = new HashMap<>();

        // 收集所有已知關鍵字名稱
        List<String> knownTerms = new ArrayList<>();
        for (Keywords kw : existingKeywords) {
            knownTerms.add(kw.name);
        }

        // 只取第一輪排名前 5 名的高分網站來分析特徵詞彙
        int limit = Math.min(5, topTrees.size());
        for (int i = 0; i < limit; i++) {
            WebTree tree = topTrees.get(i);
            String titleText = tree.root.webPage.name != null ? tree.root.webPage.name : "";
            String bodyText = tree.root.webPage.content != null ? tree.root.webPage.content : "";
            String combinedText = titleText + " " + bodyText;

            // 擷取 2 到 10 個字的連續中文詞彙進行統計
            Matcher matcher = Pattern.compile("[\\u4e00-\\u9fa5]{2,5}").matcher(combinedText); // 中文詞彙或英文詞組
            while (matcher.find()) {
                String term = matcher.group().trim();
                wordFreq.put(term, wordFreq.getOrDefault(term, 0) + 1);
            }
        }

        // 使用 Max-Heap (PriorityQueue) 依照出現次數由高到低排序
        PriorityQueue<Map.Entry<String, Integer>> maxHeap =
            new PriorityQueue<>((a, b) -> b.getValue().compareTo(a.getValue()));
        maxHeap.addAll(wordFreq.entrySet());

        List<Keywords> derivedList = new ArrayList<>();
        while (!maxHeap.isEmpty() && derivedList.size() < 5) { // 只萃取最多 5 個新關鍵字
            Map.Entry<String, Integer> topEntry = maxHeap.poll();
            String newTerm = topEntry.getKey();
            int freq = topEntry.getValue();

            // 出現次數未達 2 次就停止（因為後面次數只會更低）
            if (freq < 2) {
                break;
            }

            // 檢查這個新詞是否與已知關鍵字重複或互相包含（例如「巡迴演出」包含「巡迴」）
            boolean isOverlap = false;
            for (String existing : knownTerms) {
                if (newTerm.contains(existing) || existing.contains(newTerm)) {
                    isOverlap = true;
                    break;
                }
            }

            // 如果有重疊就跳過，繼續找下一個高頻詞
            if (isOverlap) {
                continue;
            }

            // 動態計算權重（每次 +2.0 分，最高上限 25.0 分）
            double dynamicWeight = Math.min(freq * 2.0, 25.0);
            derivedList.add(new Keywords(newTerm, dynamicWeight));

            // 把剛選中的高頻率詞也加入已知清單，避免下一個候選詞跟它重複
            knownTerms.add(newTerm);

            System.out.println("Stage 4 萃取出相關關鍵字 -> " + newTerm
                    + " (出現次數 " + freq + ", 設定權重 " + dynamicWeight + ")");
        }

        return derivedList;
    }

    // 精簡版預設關鍵字權重表（包含過期年份扣分機制）
    private ArrayList<Keywords> initDefaultKeywords() {
        ArrayList<Keywords> keywords = new ArrayList<>();
        addBatch(keywords, 10.0, "2026", "2027");
        addBatch(keywords, 50.0, "售票時間", "開賣", "預售", "購票", "票價", "座位圖", "實名制",
             "加場", "場次", "演出日期", "演出時間", "演出地點", "主辦單位", "VIP區", "身障席");
        // 售票平台
        addBatch(keywords, 40.0, "拓元", "tixCraft", "KKTIX", "寬宏", "年代售票", "ibon售票", "Live Nation");
        // 場館
        addBatch(keywords, 30.0, "臺北小巨蛋", "台北小巨蛋", "臺北大巨蛋", "台北大巨蛋", "高雄巨蛋", "高雄國家體育場", "dome", "arena", "stadium");
        // 演唱會
        addBatch(keywords, 10.0, "演唱會", "巡迴", "見面會", "world tour", "tour", "concert", "fanmeeting", "tickets");
        addBatch(keywords, -60.0, "2025", "2024", "2023", "2022", "2021", "2020", "2019", "2018", "2017", "2016");
        addBatch(keywords, -40.0, "演出結束");
        addBatch(keywords, -20.0, "2026年1月", "2026年2月", "2026年3月", "2026年4月", "2026年5月",
             "2026年6月", "2026年7月", "2026年8月", "2026年9月", "2026年10月");

        // 次相關
        addBatch(keywords, -20.0, "專輯", "歌詞", "單曲", "新歌", "排行榜");

        // 完全不相關
        addBatch(keywords, -100.0, "訂房", "住宿", "飯店", "民宿", "機票", "優惠碼", "折扣碼", "緋聞", "八卦");
        return keywords;
    }

    private void addBatch(List<Keywords> list, double weight, String... words) {
        for (String word : words) {
            list.add(new Keywords(word, weight));
        }
    }    
    
    private void printFinalResults(List<WebTree> trees) {
        System.out.println("---- Stage 4 最終排名結果 -----");
        for (int i = 0; i < trees.size(); i++) {
            WebTree tree = trees.get(i);
            System.out.println("\nRank " + (i + 1) + " - " + tree.root.webPage.name
                    + "\n| Average Site Score - " + tree.getFinalSiteScore()
                    + " (Total Pages - " + tree.root.getTreeSize() + ")"
                    + "\n| URL - " + tree.root.webPage.url);
            System.out.println("網站樹狀結構");
            tree.printTree();
            System.out.println("--------------------------------------------------");
        }
    }
}