package com.vpm.Accounts.Service.Accounts;



import java.util.List;
import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import com.vpm.Accounts.Entity.Units;
import com.vpm.Accounts.Repository.ProductRepository;
import com.vpm.Accounts.Repository.UnitsRepository;

@Service
@Transactional
public class UnitsService {

    private final UnitsRepository unitsRepository;
    private final ProductRepository productRepository;

    public UnitsService(
            UnitsRepository unitsRepository,
            ProductRepository productRepository) {
        this.unitsRepository = unitsRepository;
        this.productRepository = productRepository;
    }

    @Transactional(readOnly = true)
    public List<Units> getAllUnits() {
        return unitsRepository.findAll()
                .stream()
                .sorted((a, b) ->
                        a.getUnitName().compareToIgnoreCase(b.getUnitName()))
                .toList();
    }

    @Transactional(readOnly = true)
    public Units getUnitById(Long id) {
        validateId(id);

        return unitsRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Unit not found with ID: " + id));
    }

    public Units createUnit(Units request) {
        validateRequest(request);

        String unitName = normalizeName(request.getUnitName());
        String unitSymbol = normalizeSymbol(request.getUnitSymbol());

        if (unitsRepository.existsByUnitNameIgnoreCase(unitName)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A unit with this name already exists");
        }

        if (unitsRepository.existsByUnitSymbolIgnoreCase(unitSymbol)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A unit with this symbol already exists");
        }

        Units unit = new Units(
                unitName,
                unitSymbol,
                normalizeDescription(request.getDescription()));

        return unitsRepository.save(unit);
    }

    public Units updateUnit(Long id, Units request) {
        validateId(id);
        validateRequest(request);

        Units existing = getUnitById(id);

        String unitName = normalizeName(request.getUnitName());
        String unitSymbol = normalizeSymbol(request.getUnitSymbol());

        if (unitsRepository.existsByUnitNameIgnoreCaseAndIdNot(
                unitName, id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Another unit already uses this name");
        }

        if (unitsRepository.existsByUnitSymbolIgnoreCaseAndIdNot(
                unitSymbol, id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Another unit already uses this symbol");
        }

        existing.setUnitName(unitName);
        existing.setUnitSymbol(unitSymbol);
        existing.setDescription(
                normalizeDescription(request.getDescription()));

        return unitsRepository.save(existing);
    }

    public void deleteUnit(Long id) {
        validateId(id);

        Units unit = getUnitById(id);

        if (productRepository.existsByUnit_Id(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cannot delete this unit because it is assigned "
                    + "to one or more products. Update those products first.");
        }

        unitsRepository.delete(unit);
    }

    private void validateRequest(Units request) {
        if (request == null) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unit request body is required");
        }

        if (request.getUnitName() == null
                || request.getUnitName().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unit name is required");
        }

        if (request.getUnitName().trim().length() > 50) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unit name cannot exceed 50 characters");
        }

        if (request.getUnitSymbol() == null
                || request.getUnitSymbol().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unit symbol is required");
        }

        if (request.getUnitSymbol().trim().length() > 10) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Unit symbol cannot exceed 10 characters");
        }

        if (request.getDescription() != null
                && request.getDescription().trim().length() > 255) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Description cannot exceed 255 characters");
        }
    }

    private void validateId(Long id) {
        if (id == null || id <= 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "A valid unit ID is required");
        }
    }

    private String normalizeName(String value) {
        return value == null ? "" : value.trim();
    }

    private String normalizeSymbol(String value) {
        return value.trim().toUpperCase(Locale.ROOT);
    }

    private String normalizeDescription(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }
}