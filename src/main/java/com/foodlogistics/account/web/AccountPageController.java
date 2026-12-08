package com.foodlogistics.account.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class AccountPageController {

    @GetMapping("/login")
    public String login(Model model) {
        model.addAttribute("title", "로그인");
        return "com/foodlogistics/auth/login";
    }
}
