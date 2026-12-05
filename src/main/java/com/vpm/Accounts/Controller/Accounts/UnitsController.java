package com.vpm.Accounts.Controller.Accounts;


import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.web.server.ResponseStatusException;

import com.vpm.Accounts.Entity.Units;
import com.vpm.Accounts.Service.Accounts.UnitsService;

@RestController
@RequestMapping("/api/units")
public class UnitsController {

    private final UnitsService unitsService;

    public UnitsController(UnitsService unitsService) {
        this.unitsService = unitsService;
    }

    // GET /api/units
    @GetMapping
    public ResponseEntity<List<Units>> getAllUnits() {
        return ResponseEntity.ok(unitsService.getAllUnits());
    }

    // GET /api/units/1
    @GetMapping("/{id}")
    public ResponseEntity<Units> getUnitById(
            @PathVariable Long id) {
        return ResponseEntity.ok(unitsService.getUnitById(id));
    }

    // POST /api/units
    @PostMapping
    public ResponseEntity<Units> createUnit(
            @RequestBody Units request) {
        try {
            Units saved = unitsService.createUnit(request);
            return ResponseEntity.status(HttpStatus.CREATED).body(saved);
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (DataIntegrityViolationException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A unit with this name or symbol already exists");
        } catch (IllegalArgumentException exception) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    exception.getMessage());
        }
    }

    // PUT /api/units/1
    @PutMapping("/{id}")
    public ResponseEntity<Units> updateUnit(
            @PathVariable Long id,
            @RequestBody Units request) {
        return ResponseEntity.ok(
                unitsService.updateUnit(id, request));
    }

    // DELETE /api/units/1
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteUnit(
            @PathVariable Long id) {
        unitsService.deleteUnit(id);

        return ResponseEntity.noContent().build();
    }
}