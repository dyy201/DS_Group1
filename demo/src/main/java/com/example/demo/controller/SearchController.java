package com.example.demo.controller;

import com.example.demo.model.WebTree;
import com.example.demo.service.SearchEngineService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class SearchController {

    @Autowired
    private SearchEngineService searchEngineService;

        @GetMapping("/api/search")
    public List<Map<String, String>> search(@RequestParam("query") String query) {
        List<WebTree> rankedTrees = searchEngineService.searchAndRank(query);

        List<Map<String, String>> results = new ArrayList<>();
        for (WebTree tree : rankedTrees) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("title", tree.root.webPage.name);
            item.put("url", tree.root.webPage.url);
            item.put("score", String.format("%.1f", tree.getFinalSiteScore()));
            results.add(item);
        }
        return results;
    }
}