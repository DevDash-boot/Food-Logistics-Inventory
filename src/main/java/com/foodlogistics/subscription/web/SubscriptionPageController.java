package com.foodlogistics.subscription.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SubscriptionPageController {

    @GetMapping("/subscription")
    public String index(Model model) {
        model.addAttribute("title", "구독·결제");
        return "subscription/index";
    }
}
