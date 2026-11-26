package com.ticketing.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class HoldRequest {

    @NotNull(message = "seatId is required")
    private Long seatId;

    @NotBlank(message = "userId is required")
    private String userId;
}