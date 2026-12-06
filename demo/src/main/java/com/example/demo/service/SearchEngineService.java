package com.example.demo.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.example.demo.model.Keywords;
import com.example.demo.model.WebPage;
import com.example.demo.model.WebTree;

@Service
public class SearchEngineService {

    // 讓 Spring Boot 自動幫你把大寫的 TavilySearchService 實體化並放進這個小寫變數裡
    @Autowired
    private TavilySearchService tavilySearchService;

    // 把原本的 main 改寫成可接收前端關鍵字、並回傳排序結果清單的方法
    public List<WebTree> searchAndRank(String searchKeyword) {
        ArrayList<WebTree> trees = new ArrayList<>();

        try {
            // 1. 保留你原本設定的關鍵字與權重
            ArrayList<Keywords> keywords = new ArrayList<>();
            keywords.add(new Keywords("見面會", 50.0));
            keywords.add(new Keywords("巡迴", 50.0));
            keywords.add(new Keywords("演唱會", 50.0));
            keywords.add(new Keywords("拓元", 20.0));
            keywords.add(new Keywords("tixCraft", 20.0));
            keywords.add(new Keywords("KKTIX", 20.0));
            keywords.add(new Keywords("寬宏", 20.0));
            keywords.add(new Keywords("年代售票", 20.0));
            keywords.add(new Keywords("ibon售票", 20.0));
            keywords.add(new Keywords("Live Nation", 15.0));
            keywords.add(new Keywords("tickets", 10.0));
            keywords.add(new Keywords("concert information", 10.0));
            keywords.add(new Keywords("演出地點", 10.0));
            keywords.add(new Keywords("演出時間", 10.0));
            keywords.add(new Keywords("演出日期", 10.0));
            keywords.add(new Keywords("票價", 10.0));
            keywords.add(new Keywords("VIP區", 10.0));
            keywords.add(new Keywords("臺北小巨蛋", 10.0));
            keywords.add(new Keywords("台北小巨蛋", 10.0));
            keywords.add(new Keywords("臺北大巨蛋", 10.0));
            keywords.add(new Keywords("台北大巨蛋", 10.0));
            keywords.add(new Keywords("高雄巨蛋", 10.0));
            keywords.add(new Keywords("高雄國家體育場", 10.0));
            keywords.add(new Keywords("world tour", 5.0));
            keywords.add(new Keywords("tour", 5.0));
            keywords.add(new Keywords("concert", 5.0));
            keywords.add(new Keywords("fanmeeting", 5.0));
            keywords.add(new Keywords("2026年10月", 1.0));
            keywords.add(new Keywords("2026年11月", 1.0));
            keywords.add(new Keywords("2026年12月", 1.0));
            keywords.add(new Keywords("2026.10", 1.0));
            keywords.add(new Keywords("2026.11", 1.0));
            keywords.add(new Keywords("2026.12", 1.0));
            keywords.add(new Keywords("2026-10", 1.0));
            keywords.add(new Keywords("2026-11", 1.0));
            keywords.add(new Keywords("2026-12", 1.0));
            keywords.add(new Keywords("2026", 1.0));
            keywords.add(new Keywords("2027", 1.0));

            // 2. 透過小寫變數呼叫你的搜尋功能，並傳入方法參數 searchKeyword
            Map<String, String> searchResults = tavilySearchService.search(searchKeyword);
            System.out.println("Tavily 搜尋到 " + searchResults.size() + " 個結果");

            // 3. 計算每個網頁的分數
            for (Map.Entry<String, String> entry : searchResults.entrySet()) {
                String title = entry.getKey();
                String url = entry.getValue();

                try {
                    WebPage webPage = new WebPage(url, title);
                    WebTree tree = new WebTree(webPage);

                    tree.buildTree(2, 3); // 建立樹狀結構，最大深度 2，每個節點最多 3 個子節點
                    tree.setPostOrderScore(keywords); // 計算每個節點的分數，並將子節點分數加權累加到父節點
                    trees.add(tree);
                } catch (Exception siteEx) {
                    System.err.println("分析單一網站失敗 (" + url + ") - " + siteEx.getMessage());
                }
            }

            // 4. 依照 score 由高到低進行排序
            trees.sort((treeA, treeB) -> Double.compare(treeB.getFinalSiteScore(), treeA.getFinalSiteScore()));

            // 5. 在後端終端機保留印出結果方便除錯
            System.out.println("---- stage 3 ranking results -----");
            for (int i = 0; i < trees.size(); i++) {
                WebTree tree = trees.get(i);
                System.out.println("\nRank " + (i + 1) + ": " + tree.root.webPage.name 
                                   + "\n| Average Site Score: " + tree.getFinalSiteScore()
                                   + " (Total Pages: " + tree.root.getTreeSize() + ")"
                                   + "\n| URL: " + tree.root.webPage.url);
                System.out.println("網站樹狀結構：");
                tree.printTree();
                System.out.println("--------------------------------------------------");
            }

        } catch (Exception e) {
            System.err.println("計算過程發生錯誤：" + e.getMessage());
        }

        // 6. 把排好序的結果交給 Controller 顯示在網頁上
        return trees;
    }
}