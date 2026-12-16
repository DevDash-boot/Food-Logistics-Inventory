package com.foodlogistics.subscription.web;

import com.foodlogistics.subscription.portone.PortOneProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
@RequiredArgsConstructor
public class SubscriptionPageController {

    private final PortOneProperties portOneProperties;

    @GetMapping("/subscription")
    public String index(Model model) {
        model.addAttribute("title", "구독·결제");
        model.addAttribute("portOneStoreId", portOneProperties.getStoreId());
        model.addAttribute("portOneChannelKey", portOneProperties.getChannelKey());
        return "subscription/index";
    }
}