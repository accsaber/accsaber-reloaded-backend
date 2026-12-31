package com.accsaber.backend.model.dto.response.item;

import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class EssenceBalanceResponse {

    private long balance;

    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Long reserved;
}
