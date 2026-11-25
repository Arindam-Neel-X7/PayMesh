package com.paymesh.account.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateAccountRequest(

        @NotBlank(message = "VPA is required")
        @Size(max = 100,
                message = "VPA must not exceed 100 characters")
        @Pattern(
                regexp = "^[a-zA-Z0-9][a-zA-Z0-9._-]*@[a-zA-Z0-9][a-zA-Z0-9._-]*$",
                message = "Invalid VPA format"
        )
        String vpa,

        @NotBlank(message = "Account holder name is required")
        @Size(max = 150,
                message = "Holder name must not exceed 150 characters")
        String holderName

) {
}