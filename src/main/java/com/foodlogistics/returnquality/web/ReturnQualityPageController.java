package com.foodlogistics.returnquality.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class ReturnQualityPageController {

    @GetMapping("/returns")
    public String index(Model model) {
        model.addAttribute("title", "반품·품질");
        return "returnquality/index";
    }
}
