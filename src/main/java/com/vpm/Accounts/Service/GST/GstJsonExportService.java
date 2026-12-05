package com.vpm.Accounts.Service.GST;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vpm.Accounts.Service.GST.Gstr1DetailedService.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * NEW: draft JSON for the GST offline utility / portal upload.
 * Tables exported: b2b, b2cl, b2cs, exp, cdnr, cdnur, nil (GSTR-1) and 3.1/3.1.1/3.2/4/5 (GSTR-3B).
 * NOT exported: hsn and doc_issue (portal schema changed; use the HSN/document reports and enter or
 * import them with the portal's own template). ALWAYS validate in the official tool before filing.
 */
@Service
@Transactional(readOnly = true)
public class GstJsonExportService {
    private static final DateTimeFormatter D = DateTimeFormatter.ofPattern("dd-MM-yyyy");
    private final Gstr1DetailedService gstr1;
    private final GSTComplianceService compliance;
    private final ObjectMapper om;

    public GstJsonExportService(Gstr1DetailedService gstr1, GSTComplianceService compliance, ObjectMapper om) {
        this.gstr1 = gstr1; this.compliance = compliance; this.om = om;
    }

    // ------------------------------ GSTR-1 ------------------------------
    public Map<String, Object> gstr1Json(LocalDate from, LocalDate to, Long registrationId) {
        Report r = gstr1.build(from, to, registrationId);
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", r.gstin());
        root.put("fp", String.format("%02d%d", from.getMonthValue(), from.getYear()));

        Map<String, List<Map<String, Object>>> byCtin = new LinkedHashMap<>();
        for (InvoiceRow i : r.b2b()) {
            Map<String, Object> inv = new LinkedHashMap<>();
            inv.put("inum", i.invoiceNo()); inv.put("idt", i.invoiceDate().format(D)); inv.put("val", i.invoiceValue());
            inv.put("pos", i.placeOfSupply()); inv.put("rchrg", i.reverseCharge()); inv.put("inv_typ", "R");
            if (i.irn() != null && !i.irn().isBlank()) inv.put("irn", i.irn());
            inv.put("itms", items(i.items(), true));
            byCtin.computeIfAbsent(i.ctin(), k -> new ArrayList<>()).add(inv);
        }
        if (!byCtin.isEmpty()) root.put("b2b", group("ctin", "inv", byCtin));

        Map<String, List<Map<String, Object>>> byPos = new LinkedHashMap<>();
        for (InvoiceRow i : r.b2cl()) {
            Map<String, Object> inv = new LinkedHashMap<>();
            inv.put("inum", i.invoiceNo()); inv.put("idt", i.invoiceDate().format(D)); inv.put("val", i.invoiceValue());
            inv.put("itms", items(i.items(), false));
            byPos.computeIfAbsent(i.placeOfSupply(), k -> new ArrayList<>()).add(inv);
        }
        if (!byPos.isEmpty()) root.put("b2cl", group("pos", "inv", byPos));

        List<Map<String, Object>> b2cs = new ArrayList<>();
        for (B2csRow s : r.b2cs()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sply_ty", s.supplyType()); m.put("rt", s.rate()); m.put("typ", "OE"); m.put("pos", s.placeOfSupply());
            m.put("txval", s.amounts().taxable());
            if ("INTER".equals(s.supplyType())) m.put("iamt", s.amounts().igst());
            else { m.put("camt", s.amounts().cgst()); m.put("samt", s.amounts().sgst()); }
            m.put("csamt", s.amounts().cess());
            b2cs.add(m);
        }
        if (!b2cs.isEmpty()) root.put("b2cs", b2cs);

        Map<String, List<Map<String, Object>>> byExp = new LinkedHashMap<>();
        for (ExportRow e : r.exports()) {
            Map<String, Object> inv = new LinkedHashMap<>();
            inv.put("inum", e.invoiceNo()); inv.put("idt", e.invoiceDate().format(D)); inv.put("val", e.invoiceValue());
            List<Map<String, Object>> flat = new ArrayList<>();
            for (RateAmt a : e.items()) flat.add(detail(a, false));
            inv.put("itms", flat);
            byExp.computeIfAbsent(e.exportType(), k -> new ArrayList<>()).add(inv);
        }
        if (!byExp.isEmpty()) root.put("exp", group("exp_typ", "inv", byExp));

        Map<String, List<Map<String, Object>>> byNote = new LinkedHashMap<>();
        for (NoteRow n : r.cdnr()) {
            Map<String, Object> nt = noteMap(n);
            nt.put("rchrg", "N"); nt.put("inv_typ", "R");
            nt.put("itms", items(n.items(), true));
            byNote.computeIfAbsent(n.ctin(), k -> new ArrayList<>()).add(nt);
        }
        if (!byNote.isEmpty()) root.put("cdnr", group("ctin", "nt", byNote));

        List<Map<String, Object>> cdnur = new ArrayList<>();
        for (NoteRow n : r.cdnur()) {
            Map<String, Object> nt = new LinkedHashMap<>();
            nt.put("typ", n.urType()); nt.putAll(noteMap(n)); nt.put("itms", items(n.items(), false));
            cdnur.add(nt);
        }
        if (!cdnur.isEmpty()) root.put("cdnur", cdnur);

        List<Map<String, Object>> nil = new ArrayList<>();
        for (NilRow n : r.nilExemptNonGst()) {
            if (n.nilRated().signum() == 0 && n.exempted().signum() == 0 && n.nonGst().signum() == 0) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("sply_ty", n.supplyCode()); m.put("expt_amt", n.exempted()); m.put("nil_amt", n.nilRated()); m.put("ngsup_amt", n.nonGst());
            nil.add(m);
        }
        if (!nil.isEmpty()) root.put("nil", Map.of("inv", nil));
        return root;
    }

    private Map<String, Object> noteMap(NoteRow n) {
        Map<String, Object> nt = new LinkedHashMap<>();
        nt.put("ntty", n.noteType()); nt.put("nt_num", n.noteNo()); nt.put("nt_dt", n.noteDate().format(D));
        nt.put("val", n.noteValue()); nt.put("pos", n.placeOfSupply());
        return nt;
    }
    private List<Map<String, Object>> group(String key, String child, Map<String, List<Map<String, Object>>> src) {
        List<Map<String, Object>> out = new ArrayList<>();
        src.forEach((k, v) -> { Map<String, Object> m = new LinkedHashMap<>(); m.put(key, k); m.put(child, v); out.add(m); });
        return out;
    }
    private List<Map<String, Object>> items(List<RateAmt> items, boolean full) {
        List<Map<String, Object>> out = new ArrayList<>();
        int num = 1;
        for (RateAmt it : items) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("num", num++); m.put("itm_det", detail(it, full));
            out.add(m);
        }
        return out;
    }
    private Map<String, Object> detail(RateAmt it, boolean full) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("rt", it.rate()); d.put("txval", it.amounts().taxable()); d.put("iamt", it.amounts().igst());
        if (full) { d.put("camt", it.amounts().cgst()); d.put("samt", it.amounts().sgst()); }
        d.put("csamt", it.amounts().cess());
        return d;
    }

    // ------------------------------ GSTR-3B ------------------------------
    public Map<String, Object> gstr3bJson(String period, Long registrationId) {
        JsonNode t = om.valueToTree(compliance.preparation(period, registrationId));
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("gstin", t.path("gstin").asText());
        root.put("ret_period", period.substring(5, 7) + period.substring(0, 4));

        JsonNode s31 = t.path("section31");
        Map<String, Object> sup = new LinkedHashMap<>();
        sup.put("osup_det", heads(s31.path("outwardTaxable"), true));
        sup.put("osup_zero", heads(s31.path("zeroRated"), false));
        sup.put("osup_nil_exmp", Map.of("txval", dec(s31.path("nilExempt").path("taxableValue"))));
        sup.put("isup_rev", heads(s31.path("inwardReverseCharge"), true));
        sup.put("osup_nongst", Map.of("txval", dec(s31.path("nonGstOutward").path("taxableValue"))));
        root.put("sup_details", sup);

        List<Map<String, Object>> unreg = new ArrayList<>();
        for (JsonNode n : t.path("section32")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("pos", n.path("placeOfSupply").asText()); m.put("txval", dec(n.path("taxableValue"))); m.put("iamt", dec(n.path("igst")));
            unreg.add(m);
        }
        Map<String, Object> inter = new LinkedHashMap<>();
        inter.put("unreg_details", unreg); inter.put("comp_details", List.of()); inter.put("uin_details", List.of());
        root.put("inter_sup", inter);

        JsonNode s4 = t.path("section4");
        Map<String, Object> itc = new LinkedHashMap<>();
        itc.put("itc_avl", List.of(itcRow(s4.path("itcAvailable"))));
        itc.put("itc_rev", List.of(itcRow(s4.path("itcReversed"))));
        Map<String, Object> net = itcRow(s4.path("netItc"));
        net.remove("ty");
        itc.put("itc_net", net);
        itc.put("itc_inelg", List.of(itcRow(s4.path("ineligibleItc"))));
        root.put("itc_elg", itc);

        JsonNode s5 = t.path("section5");
        BigDecimal gstInter = dec(s5.path("exempt").path("interState").path("taxableValue")).add(dec(s5.path("nilRated").path("interState").path("taxableValue")));
        BigDecimal gstIntra = dec(s5.path("exempt").path("intraState").path("taxableValue")).add(dec(s5.path("nilRated").path("intraState").path("taxableValue")));
        List<Map<String, Object>> inward = new ArrayList<>();
        inward.add(Map.of("ty", "GST", "inter", gstInter, "intra", gstIntra));
        inward.add(Map.of("ty", "NONGST", "inter", dec(s5.path("nonGst").path("interState").path("taxableValue")),
                "intra", dec(s5.path("nonGst").path("intraState").path("taxableValue"))));
        root.put("inward_sup", Map.of("isup_details", inward));
        return root;
    }

    private Map<String, Object> itcRow(JsonNode n) {
        // The books do not classify ITC into IMPG/IMPS/ISRC/ISD; everything goes under "OTH".
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ty", "OTH"); m.put("iamt", dec(n.path("igst"))); m.put("camt", dec(n.path("cgst")));
        m.put("samt", dec(n.path("sgst"))); m.put("csamt", dec(n.path("cess")));
        return m;
    }
    private Map<String, Object> heads(JsonNode n, boolean full) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("txval", dec(n.path("taxableValue"))); m.put("iamt", dec(n.path("igst")));
        if (full) { m.put("camt", dec(n.path("cgst"))); m.put("samt", dec(n.path("sgst"))); }
        m.put("csamt", dec(n.path("cess")));
        return m;
    }
    private BigDecimal dec(JsonNode n) { return n == null || n.isMissingNode() || n.isNull() ? BigDecimal.ZERO : n.decimalValue(); }
}