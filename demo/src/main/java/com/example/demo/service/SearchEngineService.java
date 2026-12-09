package com.example.demo.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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

        // 1. 初始化關鍵字權重表 並將使用者輸入的搜尋字串加入權重表 歌手名字自動有100分
        ArrayList<Keywords> keywords = initDefaultKeywords();
        keywords.add(new Keywords(rawQuery, 200.0));

        // 2. Stage 3 核心——搜尋演唱會相關網站、建立樹狀結構、後序走訪計分、排序
        System.out.println("====== 第一輪分析開始 (Stage 3 Initial Search) ======");
        ArrayList<WebTree> firstRoundTrees = runStage3Analysis(rawQuery, rawQuery, keywords);

        if (firstRoundTrees.isEmpty()) {
            return firstRoundTrees;
        }

        // 3. Stage 4 核心——從第一輪高分網站中自動萃取出相關關鍵字
        System.out.println("====== Stage 4 開始萃取相關關鍵字 (Derive Relative Keywords) ======");
        List<Keywords> relativeKeywords = deriveRelativeKeywords(firstRoundTrees, keywords);

        if (relativeKeywords.isEmpty()) {
            System.out.println("未發現額外高頻關鍵字，直接回傳第一輪結果");
            return firstRoundTrees;
        }

        // 將自動挖掘出的新關鍵字加入總權重表，並把最強的新詞加進搜尋字串 把前兩個常出現的詞再搜尋一次
        keywords.addAll(relativeKeywords);
        String expandedQuery = rawQuery + " " + relativeKeywords.get(0).name;
        if (relativeKeywords.size() >= 2) {
        expandedQuery += " " + relativeKeywords.get(1).name;
        }

        // 4. 第二輪迭代分析——帶著擴充後的關鍵字重複執行 Stage 3
        System.out.println("====== 第二輪迭代分析開始 (Stage 4 Iterative Stage 3) ======");
        ArrayList<WebTree> finalTrees = runStage3Analysis(expandedQuery, rawQuery, keywords);

        // 印出最終排名結果
        printFinalResults(finalTrees);

        return finalTrees;
    }

    // 獨立封裝的 Stage 3 分析模組（只搜尋演唱會 -> 建樹 -> 後序算分 -> 排序）
    private ArrayList<WebTree> runStage3Analysis(String queryBase, String artist, ArrayList<Keywords> keywords) {
        ArrayList<WebTree> trees = new ArrayList<>();

        try {
            // 自動補上「演唱會」（若使用者已自行輸入則不重複添加）
            String concertQuery = queryBase + " 演唱會 售票 2026 2027";
            System.out.println("送出搜尋 -> " + concertQuery);

            Map<String, String> searchResults = tavilySearchService.search(concertQuery);
            System.out.println("Tavily 搜尋到 " + searchResults.size() + " 個網站");

            // 建立網頁多叉樹並執行後序走訪計分
            for (Map.Entry<String, String> entry : searchResults.entrySet()) {
                String title = entry.getKey();
                String url = entry.getValue();

                try {
                    WebPage webPage = new WebPage(url, title);
                    WebTree tree = new WebTree(webPage);

                    tree.buildTree(2, 2);
                    tree.setPostOrderScore(keywords);

                    // 過濾掉完全無關或過期年份被扣成50分以下的網站
                    if (tree.getFinalSiteScore() > 50) {
                        trees.add(tree);
                    }
                } catch (Exception siteEx) {
                    System.err.println("分析單一網站失敗 (" + url + ") - " + siteEx.getMessage());
                }
            }

            // 純粹依照綜合平均分數由高到低進行排序
            trees.sort((treeA, treeB) -> Double.compare(treeB.getFinalSiteScore(), treeA.getFinalSiteScore()));

        } catch (Exception e) {
            System.err.println("Stage 3 執行過程發生錯誤 - " + e.getMessage());
        }

        return trees;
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
        addBatch(keywords, 50.0, "售票時間", "開賣", "預售", "購票", "票價", "座位圖", "實名制",
             "加場", "場次", "演出日期", "演出時間", "演出地點", "主辦單位", "VIP區", "身障席");
        // 售票平台
        addBatch(keywords, 40.0, "拓元", "tixCraft", "KKTIX", "寬宏", "年代售票", "ibon售票", "Live Nation");
        // 場館
        addBatch(keywords, 30.0, "臺北小巨蛋", "台北小巨蛋", "臺北大巨蛋", "台北大巨蛋", "高雄巨蛋", "高雄國家體育場", "dome", "arena", "stadium");
        // 演唱會
        addBatch(keywords, 10.0, "演唱會", "巡迴", "見面會", "world tour", "tour", "concert", "fanmeeting", "tickets");
        // 年份
        addBatch(keywords, 10.0, "2026", "2027");
        addBatch(keywords, -60.0, "2025", "2024", "2023", "2022", "2021", "2020", "2019", "2018", "2017", "2016");
        addBatch(keywords, -40.0, "演出結束");
        addBatch(keywords, -60.0, "2026年1月", "2026年2月", "2026年3月", "2026年4月", "2026年5月",
             "2026年6月", "2026年7月", "2026年8月", "2026年9月", "2026年10月");
        // 離題：訂房旅遊與音樂作品類

        //次相關的詞 像音樂等等
        addBatch(keywords, -50.0, "專輯", "歌詞", "歌單", "單曲", "新歌", "排行榜");

        //完全不相關的詞 像旅遊訂房八卦等等
        addBatch(keywords, -100.0, "訂房", "住宿", "飯店", "民宿", "機票", "旅遊", "優惠碼", "折扣碼", "緋聞", "八卦", "雜誌", "金融", "小說", "漫畫","遊戲", "名人", "花邊");
        return keywords;
    }

    private void addBatch(List<Keywords> list, double weight, String... words) {
        for (String word : words) {
            list.add(new Keywords(word, weight));
        }
    }

    // 定義一組常見的「總整理」或「行事曆」等詞彙，用於過濾掉不相關的網站
    private static final String[] ROUNDUP_WORDS = {
        "總整理", "行事曆", "行程表", "上半年", "下半年", "必看", "大全", "清單", "總表", "roundup", "calendar", "schedule", "lineup", "list of"
    };

    private boolean isRoundupTitle(String title, String artist) {
        if (title == null) {
            return false;
        }
        String t = title.toLowerCase();
        if (t.contains(artist.toLowerCase())) {
            return false;
        }
        for (String w : ROUNDUP_WORDS) {
            if (t.contains(w)) {
                return true;
            }
        }
        return false;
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