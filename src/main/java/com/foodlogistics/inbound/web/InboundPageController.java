package com.foodlogistics.inbound.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class InboundPageController {

    @GetMapping("/inbound")
    public String index(Model model) {
        model.addAttribute("title", "입고");
        return "inbound/index";
    }

    @GetMapping("/inbound/putaway")
    public String putaway(Model model) {
        model.addAttribute("title", "적재");
        return "inbound/putaway";
    }
}
