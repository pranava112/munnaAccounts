package com.vpm.Accounts.DTO.AI;

import java.time.LocalDate;

public class AITransactionTextRequest {

    private String text;
    private LocalDate date;

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }

    public LocalDate getDate() {
        return date;
    }

    public void setDate(LocalDate date) {
        this.date = date;
    }
}
