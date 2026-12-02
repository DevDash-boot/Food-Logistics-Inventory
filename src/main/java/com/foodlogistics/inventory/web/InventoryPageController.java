package com.foodlogistics.inventory.web;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class InventoryPageController {

    @GetMapping("/inventory")
    public String index(Model model) {
        model.addAttribute("title", "재고·창고");
        return "inventory/index";
    }
}
