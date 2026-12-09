package com.example.demo.model;

import java.io.IOException;
import java.util.ArrayList;

public class WebPage {
    public String url;
    public String name;
    public WordCounter counter;
    public double score;
    public String content = "";

    public WebPage(String url, String name) {
        this.url = url;
        this.name = name;
        this.counter = new WordCounter(url);
        this.score = 0.0;
    }

    public void setScore(ArrayList<Keywords> keywords) throws IOException {
        double rawscore = 0.0;

        for (Keywords keyword : keywords) {
            int count = Math.min(counter.countKeyword(keyword.name), 10); // 限制每個關鍵字的最大計數為 10，避免像是維基百科之類的一直出現「演唱會」之類的文字分數被洗高
            rawscore += count * keyword.weight;
        }

        // 取得網頁內容 
        this.content = counter.getContent();

        int totalWords = counter.getTotalWordCount();

        if (totalWords < 10) { // 如果總字數小於 10，直接使用 rawscore 作為分數
            this.score = rawscore;
        } else {
            this.score = rawscore / Math.log10(totalWords); // 使用 log10 來計算分數 避免因為文章本身字數長而導致分數偏高的問題
        }
    }
}