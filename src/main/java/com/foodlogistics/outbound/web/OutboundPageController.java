package com.foodlogistics.outbound.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class OutboundPageController {

    @GetMapping("/outbound")
    public String index(Model model) {
        model.addAttribute("title", "출고");
        return "outbound/index";
    }
}
