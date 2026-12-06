package com.example.demo.controller;

import com.example.demo.model.WebTree;
import com.example.demo.service.SearchEngineService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class SearchController {

    @Autowired
    private SearchEngineService searchEngineService;

    @GetMapping("/api/search")
    public Map<String, String> search(@RequestParam("query") String query) {
        List<WebTree> rankedTrees = searchEngineService.searchAndRank(query);

        Map<String, String> orderedResults = new LinkedHashMap<>();
        for (WebTree tree : rankedTrees) {
            String title = tree.root.webPage.name;
            String url = tree.root.webPage.url;
            orderedResults.put(title, url);
        }

        return orderedResults;
    }
}