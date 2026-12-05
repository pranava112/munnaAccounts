package com.vpm.Accounts.Service.GST;

import com.vpm.Accounts.DTO.GST.ReportDtos.GroupRow;
import com.vpm.Accounts.DTO.GST.ReportDtos.TaxAmounts;
import com.vpm.Accounts.Entity.GST.HsnSacCode;
import com.vpm.Accounts.Enum.HsnSacType;
import com.vpm.Accounts.Repository.GST.HsnSacCodeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class GSTAdvancedReportServiceTest {
    private static final LocalDate FROM = LocalDate.of(2026, 1, 1);
    private static final LocalDate TO = LocalDate.of(2026, 1, 31);

    @Mock private GSTReportDataService data;
    @Mock private HsnSacCodeRepository codes;
    @Mock private GSTComplianceService compliance;

    private GSTAdvancedReportService service;

    @BeforeEach
    void setUp() {
        service = new GSTAdvancedReportService(data, codes, compliance);
    }

    private void stubReportData() {
        when(codes.findAllByActiveTrueOrderByCodeAsc()).thenReturn(List.of(
                code("1001", HsnSacType.HSN),
                code("9983", HsnSacType.SAC)));
        when(data.entries(FROM, TO, null)).thenReturn(List.of(
                entry("1001", "Goods", "18"),
                entry("9983", "Service", "18"),
                entry("9999", "Unclassified code", "5"),
                entry(null, "Missing code", "5")));
    }

    @Test
    void filtersSacsAndKeepsUnmappedCodesVisibleInHsnAndAllReports() {
        stubReportData();
        assertEquals(List.of("1001 @ 18%", "UNCLASSIFIED @ 5%"), codesFor("HSN"));
        assertEquals(List.of("9983 @ 18%"), codesFor("SAC"));
        assertEquals(List.of(
                "1001 @ 18%",
                "9983 @ 18%",
                "UNCLASSIFIED (9999) @ 5%",
                "UNCLASSIFIED @ 5%"), codesFor("ALL"));
    }

    @Test
    void rejectsUnsupportedClassificationFilter() {
        assertThrows(IllegalArgumentException.class,
                () -> service.salesByCode(FROM, TO, "GOODS"));
    }

    private List<String> codesFor(String type) {
        return service.salesByCode(FROM, TO, type).stream().map(GroupRow::code).toList();
    }

    private HsnSacCode code(String value, HsnSacType type) {
        HsnSacCode code = new HsnSacCode();
        code.setCode(value);
        code.setType(type);
        code.setActive(true);
        return code;
    }

    private GSTReportDataService.Entry entry(String code, String description, String rate) {
        return new GSTReportDataService.Entry(
                1L, "SALES", "INV-1", FROM, null, null, "29", "29", "TAXABLE",
                false, code, description, null, new BigDecimal(rate), BigDecimal.ZERO,
                BigDecimal.ONE, new TaxAmounts(BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO), false);
    }
}
