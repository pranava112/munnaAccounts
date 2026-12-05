package com.vpm.Accounts.Entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.persistence.*;

@Entity
@Table(name = "units")
public class Units {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 50)
    private String unitName;

    @Column(nullable = false, unique = true, length = 10)
    private String unitSymbol;

    @Column(length = 255)
    private String description;

    public Units() {
    }

    public Units(String unitName, String unitSymbol, String description) {
        this.unitName = unitName;
        this.unitSymbol = unitSymbol;
        this.description = description;
    }

    public Long getId() {
        return id;
    }

    @JsonIgnore
    public String getName() {
        return unitName;
    }

    @JsonIgnore
    public void setName(String unitName) {
        this.unitName = unitName;
    }

    @JsonProperty("unitName")
    public String getUnitName() {
        return unitName;
    }

    @JsonProperty("unitName")
    public void setUnitName(String unitName) {
        this.unitName = unitName;
    }

    public String getUnitSymbol() {
        return unitSymbol;
    }

    public void setUnitSymbol(String unitSymbol) {
        this.unitSymbol = unitSymbol;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}