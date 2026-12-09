package com.foodlogistics.returnquality.returnorder;

import jakarta.validation.constraints.NotNull;

public record ReturnInspectionReq(@NotNull InspectionResult result, String note) {
}
