package com.manacommunity.api.controller;

import com.manacommunity.api.model.CposCrmUnit;
import com.manacommunity.api.repository.CposCrmUnitRepository;
import com.manacommunity.api.tenancy.entity.TenantDocument;
import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.api.tenancy.repository.TenantDocumentRepository;
import com.manacommunity.api.tenancy.repository.TenantRecordRepository;
import com.manacommunity.api.user.service.LoggedInUserService;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.security.UserPrincipal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@RestController
@RequestMapping({"/api/cpos", "/api/api/v1/cpos"})
@RequiredArgsConstructor
public class CposAliasController {

    private final LoggedInUserService loggedInUserService;
    private final CposCrmUnitRepository crmUnitRepository;
    private final TenantRecordRepository tenantRecordRepository;
    private final TenantDocumentRepository tenantDocumentRepository;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    private record FlatRow(Long id, String flatNumber, String towerBlock, Integer floorNumber, BigDecimal udsSqft, String verificationStatus) {}

    private List<FlatRow> loadCommunityFlats(Long communityId) {
        if (jdbcTemplate == null || communityId == null) return List.of();
        try {
            return jdbcTemplate.query(
                    "SELECT id, flat_number, tower_block, floor_number, uds_sqft, verification_status " +
                            "FROM community_flat WHERE community_id = ?",
                    (rs, idx) -> new FlatRow(
                            rs.getLong("id"),
                            rs.getString("flat_number"),
                            rs.getString("tower_block"),
                            rs.getObject("floor_number") != null ? rs.getInt("floor_number") : null,
                            rs.getBigDecimal("uds_sqft"),
                            rs.getString("verification_status")),
                    communityId);
        } catch (Exception ex) {
            log.debug("community_flat query skipped: {}", ex.getMessage());
            return List.of();
        }
    }

    private static boolean isAdminOrManager(AppUser user) {
        if (user.getRole() == null) return false;
        String r = user.getRole().toUpperCase(Locale.ROOT);
        return r.contains("ADMIN") || r.contains("MANAGER");
    }

    private static <T> Map<String, Object> paged(List<T> all, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 100));
        int from = Math.min(safePage * safeSize, all.size());
        int to = Math.min(from + safeSize, all.size());
        int totalPages = all.isEmpty() ? 0 : (int) Math.ceil((double) all.size() / safeSize);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", all.subList(from, to));
        result.put("totalElements", all.size());
        result.put("totalPages", totalPages);
        result.put("page", safePage);
        result.put("size", safeSize);
        return result;
    }

    private static String extractTowerFromFlat(String unitNumber, String fallbackTower) {
        if (fallbackTower != null && !fallbackTower.isBlank()) return fallbackTower;
        if (unitNumber != null && unitNumber.contains("-")) {
            return "Tower " + unitNumber.substring(0, unitNumber.indexOf('-')).trim();
        }
        return "Tower A";
    }

    private static Map<String, Object> mapNocRow(
            Long id, Long residentId, String nocType, String description, String statusVal,
            String nocNumber, LocalDate validUntil, LocalDate createdDate, String defaultFlat, String defaultResident) {
        String rawDesc = description != null ? description : "";
        String unitNumber = defaultFlat != null ? defaultFlat : "";
        String scheduledDate = validUntil != null ? validUntil.toString()
                : (createdDate != null ? createdDate.toString() : LocalDate.now().toString());
        if (rawDesc.startsWith("Unit ")) {
            int dotIdx = rawDesc.indexOf(" | ");
            if (dotIdx > 5) {
                unitNumber = rawDesc.substring(5, dotIdx).trim();
            }
        }
        String status = statusVal != null ? statusVal : "PENDING";
        String mappedStatus = "PENDING".equalsIgnoreCase(status) ? "PENDING_APPROVAL" : status.toUpperCase(Locale.ROOT);
        boolean cleared = "APPROVED".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", String.valueOf(id));
        row.put("unitNumber", unitNumber);
        row.put("residentName", defaultResident != null ? defaultResident : "Resident #" + residentId);
        row.put("type", nocType != null && nocType.toUpperCase(Locale.ROOT).contains("OUT") ? "MOVE_OUT" : "MOVE_IN");
        row.put("scheduledDate", scheduledDate);
        row.put("timeSlot", "10:00 AM - 01:00 PM");
        row.put("status", mappedStatus);
        row.put("securityDepositCleared", cleared);
        row.put("liftBookingConfirmed", cleared);
        row.put("notes", rawDesc);
        row.put("nocNumber", nocNumber);
        return row;
    }

    @GetMapping("/properties/mine")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getMyProperties(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        List<TenantRecord> ownerTenants = tenantRecordRepository.findByOwnerIdAndStatusNot(
                user.getId(), TenantRecord.TenantStatus.MOVED_OUT);
        List<FlatRow> flats = loadCommunityFlats(communityId);

        List<Map<String, Object>> result = new ArrayList<>();
        Set<String> seenUnits = new HashSet<>();

        for (TenantRecord tr : ownerTenants) {
            String unitNum = tr.getFlatNumber() != null ? tr.getFlatNumber() : (user.getFlatNo() != null ? user.getFlatNo() : "N/A");
            seenUnits.add(unitNum.toUpperCase(Locale.ROOT));
            Map<String, Object> property = new LinkedHashMap<>();
            property.put("id", "tenant-" + tr.getId());
            property.put("unitNumber", unitNum);
            property.put("tower", extractTowerFromFlat(unitNum, tr.getTowerName()));
            property.put("floor", 1);
            property.put("carpetAreaSqFt", 1400);
            property.put("configuration", "3BHK");
            property.put("ownershipType", "RENTED_OUT");
            property.put("ownerName", user.getFullName());
            property.put("communityId", communityId);
            property.put("communityName", user.getCommunity().getName());
            property.put("type", "RESIDENTIAL");
            property.put("status", "RENTED");

            Map<String, Object> tenantInfo = new LinkedHashMap<>();
            tenantInfo.put("name", tr.getTenantName());
            tenantInfo.put("phone", tr.getTenantPhone());
            tenantInfo.put("leaseStartDate", tr.getLeaseStartDate() != null ? tr.getLeaseStartDate().toString() : "");
            tenantInfo.put("leaseEndDate", tr.getLeaseEndDate() != null ? tr.getLeaseEndDate().toString() : "");
            tenantInfo.put("monthlyRent", tr.getMonthlyRent() != null ? tr.getMonthlyRent() : BigDecimal.ZERO);
            tenantInfo.put("depositAmount", tr.getDepositAmount() != null ? tr.getDepositAmount() : BigDecimal.ZERO);
            tenantInfo.put("policeVerificationDone", tr.getKycStatus() == TenantRecord.KycStatus.APPROVED);
            property.put("currentTenant", tenantInfo);
            property.put("estimatedMarketValue", "—");
            property.put("rentalYield", tr.getMonthlyRent() != null ? "Active Lease" : "—");
            property.put("parkingSlotsAssigned", List.of());
            result.add(property);
        }

        for (FlatRow flat : flats) {
            if (user.getFlatNo() != null && flat.flatNumber() != null && flat.flatNumber().equalsIgnoreCase(user.getFlatNo())
                    && !seenUnits.contains(flat.flatNumber().toUpperCase(Locale.ROOT))) {
                seenUnits.add(flat.flatNumber().toUpperCase(Locale.ROOT));
                Map<String, Object> property = new LinkedHashMap<>();
                property.put("id", "flat-" + flat.id());
                property.put("unitNumber", flat.flatNumber());
                property.put("tower", extractTowerFromFlat(flat.flatNumber(), flat.towerBlock()));
                property.put("floor", flat.floorNumber() != null ? flat.floorNumber() : 1);
                property.put("carpetAreaSqFt", flat.udsSqft() != null ? flat.udsSqft().intValue() : 1200);
                property.put("configuration", "3BHK");
                property.put("ownershipType", "OWNER_OCCUPIED");
                property.put("ownerName", user.getFullName());
                property.put("communityId", communityId);
                property.put("communityName", user.getCommunity().getName());
                property.put("type", "RESIDENTIAL");
                property.put("status", "OCCUPIED");
                property.put("estimatedMarketValue", "—");
                property.put("rentalYield", "—");
                property.put("parkingSlotsAssigned", List.of());
                result.add(property);
            }
        }

        if (result.isEmpty()) {
            String unitNum = user.getFlatNo() != null ? user.getFlatNo() : "N/A";
            Map<String, Object> property = new LinkedHashMap<>();
            property.put("id", String.valueOf(user.getId()));
            property.put("unitNumber", unitNum);
            property.put("tower", extractTowerFromFlat(unitNum, null));
            property.put("floor", 1);
            property.put("carpetAreaSqFt", 1200);
            property.put("configuration", "3BHK");
            property.put("ownershipType", "OWNER_OCCUPIED");
            property.put("ownerName", user.getFullName());
            property.put("communityId", communityId);
            property.put("communityName", user.getCommunity().getName());
            property.put("type", "RESIDENTIAL");
            property.put("status", "OCCUPIED");
            property.put("estimatedMarketValue", "—");
            property.put("rentalYield", "—");
            property.put("parkingSlotsAssigned", List.of());
            result.add(property);
        }

        return ResponseEntity.ok(result);
    }

    @GetMapping("/nocs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getNocs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        List<Map<String, Object>> mapped = new ArrayList<>();
        if (jdbcTemplate != null) {
            try {
                boolean admin = isAdminOrManager(user);
                String sql = admin
                        ? "SELECT id, resident_id, noc_type, description, status, noc_number, valid_until, created_at FROM noc_request WHERE community_id = ? ORDER BY created_at DESC"
                        : "SELECT id, resident_id, noc_type, description, status, noc_number, valid_until, created_at FROM noc_request WHERE resident_id = ? ORDER BY created_at DESC";
                Long key = admin ? communityId : user.getId();
                mapped = jdbcTemplate.query(sql, (rs, idx) -> {
                    Long id = rs.getLong("id");
                    Long residentId = rs.getObject("resident_id") != null ? rs.getLong("resident_id") : null;
                    Date vu = rs.getDate("valid_until");
                    Timestamp ca = rs.getTimestamp("created_at");
                    return mapNocRow(id, residentId, rs.getString("noc_type"), rs.getString("description"),
                            rs.getString("status"), rs.getString("noc_number"),
                            vu != null ? vu.toLocalDate() : null,
                            ca != null ? ca.toLocalDateTime().toLocalDate() : null,
                            user.getFlatNo(),
                            Objects.equals(residentId, user.getId()) ? user.getFullName() : "Resident #" + residentId);
                }, key);
            } catch (Exception ex) {
                log.debug("noc_request query skipped: {}", ex.getMessage());
            }
        }
        return ResponseEntity.ok(paged(mapped, page, size));
    }

    @PostMapping("/nocs")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> requestNoc(
            @RequestBody Map<String, Object> request,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        String unitNumber = request.get("unitNumber") != null ? String.valueOf(request.get("unitNumber")).trim() : (user.getFlatNo() != null ? user.getFlatNo() : "N/A");
        String type = request.get("type") != null ? String.valueOf(request.get("type")).trim().toUpperCase(Locale.ROOT) : "MOVE_IN";
        if (type.length() > 50) type = type.substring(0, 50);
        String scheduledDate = request.get("scheduledDate") != null ? String.valueOf(request.get("scheduledDate")).trim() : LocalDate.now().toString();
        String notes = request.get("notes") != null ? String.valueOf(request.get("notes")).trim() : "";

        LocalDate validUntil = null;
        try {
            validUntil = LocalDate.parse(scheduledDate.length() >= 10 ? scheduledDate.substring(0, 10) : scheduledDate);
        } catch (Exception ignored) {
        }

        String description = "Unit " + unitNumber + " | Date: " + scheduledDate + (notes.isBlank() ? "" : " | " + notes);
        String nocNumber = "NOC-" + user.getCommunity().getId() + "-" + System.currentTimeMillis();
        Long newId = System.currentTimeMillis();
        if (jdbcTemplate != null) {
            try {
                jdbcTemplate.update(
                        "INSERT INTO noc_request (community_id, resident_id, noc_type, description, status, noc_number, valid_until, created_at, updated_at) " +
                                "VALUES (?, ?, ?, ?, 'PENDING', ?, ?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                        user.getCommunity().getId(), user.getId(), type, description, nocNumber,
                        validUntil != null ? Date.valueOf(validUntil) : null);
                Long insertedId = jdbcTemplate.queryForObject(
                        "SELECT id FROM noc_request WHERE noc_number = ? ORDER BY id DESC LIMIT 1", Long.class, nocNumber);
                if (insertedId != null) newId = insertedId;
            } catch (Exception ex) {
                log.debug("noc_request insert skipped: {}", ex.getMessage());
            }
        }
        return ResponseEntity.ok(mapNocRow(newId, user.getId(), type, description, "PENDING", nocNumber,
                validUntil, LocalDate.now(), unitNumber, user.getFullName()));
    }

    @GetMapping("/finance")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getFinanceSummary(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        BigDecimal totalBilled = BigDecimal.ZERO;
        BigDecimal totalCollected = BigDecimal.ZERO;
        BigDecimal totalOutstanding = BigDecimal.ZERO;
        BigDecimal totalExpenses = BigDecimal.ZERO;
        long overdueInvoices = 0L;

        if (jdbcTemplate != null) {
            try {
                Map<String, Object> row = jdbcTemplate.queryForMap(
                        "SELECT COALESCE(SUM(total_amount),0) AS billed, " +
                                "COALESCE(SUM(CASE WHEN status='PAID' THEN total_amount ELSE 0 END),0) AS collected, " +
                                "COALESCE(SUM(CASE WHEN status IN ('PENDING','OVERDUE','PARTIALLY_PAID') THEN total_amount ELSE 0 END),0) AS outstanding, " +
                                "COUNT(CASE WHEN status='OVERDUE' THEN 1 END) AS overdue " +
                                "FROM invoice WHERE community_id = ?",
                        communityId);
                totalBilled = (BigDecimal) row.getOrDefault("billed", BigDecimal.ZERO);
                totalCollected = (BigDecimal) row.getOrDefault("collected", BigDecimal.ZERO);
                totalOutstanding = (BigDecimal) row.getOrDefault("outstanding", BigDecimal.ZERO);
                overdueInvoices = ((Number) row.getOrDefault("overdue", 0)).longValue();
            } catch (Exception ex) {
                log.debug("invoice summary skipped: {}", ex.getMessage());
            }
        }

        BigDecimal collPct = totalBilled.compareTo(BigDecimal.ZERO) > 0
                ? totalCollected.multiply(BigDecimal.valueOf(100)).divide(totalBilled, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        Map<String, Object> finance = new LinkedHashMap<>();
        finance.put("totalRevenue", totalBilled);
        finance.put("pendingDues", totalOutstanding);
        finance.put("collected", totalCollected);
        finance.put("defaulters", overdueInvoices);
        finance.put("collectionPercent", collPct);
        finance.put("totalRentalYield", collPct + "% coll.");
        finance.put("monthlyRevenue", totalCollected);
        finance.put("maintenanceDues", totalOutstanding);
        finance.put("netCashflow", totalCollected.subtract(totalExpenses));
        finance.put("taxDeductions", BigDecimal.ZERO);
        finance.put("period", LocalDate.now().getMonth().toString() + " " + LocalDate.now().getYear());
        return ResponseEntity.ok(finance);
    }

    @GetMapping("/documents")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getDocuments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        boolean admin = isAdminOrManager(user);
        List<Map<String, Object>> mapped = new ArrayList<>();
        if (jdbcTemplate != null) {
            try {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                        "SELECT id, title, category, description, owner_user_id, access_level, updated_at " +
                                "FROM document WHERE community_id = ? AND COALESCE(status,'ACTIVE') <> 'DELETED'",
                        communityId);
                for (Map<String, Object> d : rows) {
                    Long ownerId = d.get("owner_user_id") != null ? ((Number) d.get("owner_user_id")).longValue() : null;
                    String access = d.get("access_level") != null ? String.valueOf(d.get("access_level")) : "";
                    if (!admin && !Objects.equals(ownerId, user.getId()) && "OWNER_ONLY".equalsIgnoreCase(access)) {
                        continue;
                    }
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", String.valueOf(d.get("id")));
                    row.put("title", d.get("title"));
                    row.put("category", d.get("category") != null ? String.valueOf(d.get("category")) : "OTHER");
                    Object desc = d.get("description");
                    row.put("fileSize", desc != null && !String.valueOf(desc).isBlank() ? String.valueOf(desc) : "Document");
                    Object updated = d.get("updated_at");
                    row.put("lastUpdated", updated != null ? String.valueOf(updated).substring(0, Math.min(10, String.valueOf(updated).length())) : "");
                    row.put("documentUrl", "/api/documents/" + d.get("id"));
                    mapped.add(row);
                }
            } catch (Exception ex) {
                log.debug("document query skipped: {}", ex.getMessage());
            }
        }
        return ResponseEntity.ok(paged(mapped, page, size));
    }

    @GetMapping("/ai-insights")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getAiInsights(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        Long communityId = user.getCommunity().getId();
        List<Map<String, Object>> mapped = new ArrayList<>();
        if (jdbcTemplate != null) {
            try {
                List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                        "SELECT id, insight_type, title, description, recommendation, metric_value " +
                                "FROM community_insight WHERE community_id = ? AND COALESCE(dismissed, false) = false " +
                                "ORDER BY severity ASC, generated_at DESC",
                        communityId);
                for (Map<String, Object> ci : rows) {
                    String rawType = ci.get("insight_type") != null ? String.valueOf(ci.get("insight_type")).toUpperCase(Locale.ROOT) : "VALUE";
                    String uiType = rawType.contains("YIELD") ? "YIELD"
                            : (rawType.contains("LEASE") ? "LEASE"
                            : (rawType.contains("MAINT") ? "MAINTENANCE" : "VALUE"));
                    Number mv = (Number) ci.get("metric_value");
                    int confidence = mv != null && mv.intValue() > 0 && mv.intValue() <= 100 ? mv.intValue() : 85;
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", String.valueOf(ci.get("id")));
                    row.put("type", uiType);
                    row.put("title", ci.get("title"));
                    row.put("insight", ci.get("description"));
                    row.put("recommendation", ci.get("recommendation") != null ? ci.get("recommendation") : "Review community metrics for details.");
                    row.put("confidenceScore", confidence);
                    mapped.add(row);
                }
            } catch (Exception ex) {
                log.debug("community_insight query skipped: {}", ex.getMessage());
            }
        }

        Map<String, Object> insights = new LinkedHashMap<>();
        insights.put("communityId", communityId);
        insights.put("insights", mapped);
        insights.put("generatedAt", LocalDateTime.now().toString());
        return ResponseEntity.ok(insights);
    }

    private List<Map<String, Object>> buildFloorPlanUnits(Long communityId) {
        List<CposCrmUnit> crmUnits = crmUnitRepository.findByCommunityIdOrderByProjectNameAscTowerAscFloorNumberAscUnitNumberAsc(communityId);
        List<FlatRow> flats = loadCommunityFlats(communityId);
        List<TenantRecord> activeTenants = tenantRecordRepository.findByCommunityIdAndStatus(communityId, TenantRecord.TenantStatus.ACTIVE);
        Map<String, TenantRecord> tenantByFlat = activeTenants.stream()
                .filter(t -> t.getFlatNumber() != null)
                .collect(Collectors.toMap(
                        t -> t.getFlatNumber().trim().toUpperCase(Locale.ROOT),
                        t -> t,
                        (a, b) -> a));

        List<Map<String, Object>> units = new ArrayList<>();
        Set<String> seenKeys = new HashSet<>();

        for (CposCrmUnit u : crmUnits) {
            String key = (u.getTower() + "::" + u.getUnitNumber()).toUpperCase(Locale.ROOT);
            seenKeys.add(key);
            TenantRecord tr = tenantByFlat.get(u.getUnitNumber().trim().toUpperCase(Locale.ROOT));
            String mappedStatus;
            if (tr != null) {
                mappedStatus = "RENTED";
            } else if ("AVAILABLE".equalsIgnoreCase(u.getStatus())) {
                mappedStatus = "VACANT";
            } else if ("SOFT_HOLD".equalsIgnoreCase(u.getStatus())) {
                mappedStatus = "UNDER_RENOVATION";
            } else {
                mappedStatus = "OCCUPIED";
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", "crm-unit-" + u.getId());
            row.put("unitNumber", u.getUnitNumber());
            row.put("tower", u.getTower());
            row.put("floor", u.getFloorNumber() != null ? u.getFloorNumber() : 1);
            row.put("configuration", u.getConfiguration() != null ? u.getConfiguration() : "3BHK");
            row.put("status", mappedStatus);
            if (tr != null) row.put("ownerName", tr.getTenantName());
            row.put("carpetAreaSqFt", u.getCarpetAreaSqft());
            units.add(row);
        }

        for (FlatRow f : flats) {
            if (f.flatNumber() == null) continue;
            String tower = extractTowerFromFlat(f.flatNumber(), f.towerBlock());
            String key = (tower + "::" + f.flatNumber()).toUpperCase(Locale.ROOT);
            if (seenKeys.contains(key)) continue;
            seenKeys.add(key);
            TenantRecord tr = tenantByFlat.get(f.flatNumber().trim().toUpperCase(Locale.ROOT));
            String mappedStatus = tr != null ? "RENTED" : ("VERIFIED".equalsIgnoreCase(f.verificationStatus()) ? "OCCUPIED" : "VACANT");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", "flat-" + f.id());
            row.put("unitNumber", f.flatNumber());
            row.put("tower", tower);
            row.put("floor", f.floorNumber() != null ? f.floorNumber() : 1);
            row.put("configuration", "Flat");
            row.put("status", mappedStatus);
            if (tr != null) row.put("ownerName", tr.getTenantName());
            row.put("carpetAreaSqFt", f.udsSqft() != null ? f.udsSqft().intValue() : null);
            units.add(row);
        }
        return units;
    }

    @GetMapping("/units")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getUnits(
            @RequestParam(required = false) String tower,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<Map<String, Object>> filtered = buildFloorPlanUnits(user.getCommunity().getId()).stream()
                .filter(u -> tower == null || tower.isBlank() || tower.equalsIgnoreCase(String.valueOf(u.get("tower"))))
                .filter(u -> status == null || status.isBlank() || status.equalsIgnoreCase(String.valueOf(u.get("status"))))
                .toList();
        return ResponseEntity.ok(paged(filtered, page, size));
    }

    @GetMapping("/towers/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getTowersSummary(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<Map<String, Object>> units = buildFloorPlanUnits(user.getCommunity().getId());

        Map<String, List<Map<String, Object>>> byTower = units.stream()
                .collect(Collectors.groupingBy(u -> String.valueOf(u.get("tower")), LinkedHashMap::new, Collectors.toList()));

        List<Map<String, Object>> towerSummaries = new ArrayList<>();
        int totalOccupied = 0;

        for (Map.Entry<String, List<Map<String, Object>>> entry : byTower.entrySet()) {
            List<Map<String, Object>> group = entry.getValue();
            int floors = (int) group.stream().map(u -> ((Number) u.get("floor")).intValue()).distinct().count();
            int occ = (int) group.stream().filter(u -> "OCCUPIED".equals(u.get("status"))).count();
            int vac = (int) group.stream().filter(u -> "VACANT".equals(u.get("status"))).count();
            int rent = (int) group.stream().filter(u -> "RENTED".equals(u.get("status"))).count();
            totalOccupied += occ + rent;

            Map<String, Object> tw = new LinkedHashMap<>();
            tw.put("tower", entry.getKey());
            tw.put("totalFloors", Math.max(floors, 1));
            tw.put("totalUnits", group.size());
            tw.put("occupiedCount", occ);
            tw.put("vacantCount", vac);
            tw.put("rentedCount", rent);
            towerSummaries.add(tw);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("towers", towerSummaries);
        summary.put("totalTowers", towerSummaries.size());
        summary.put("totalUnits", units.size());
        summary.put("occupiedUnits", totalOccupied);
        return ResponseEntity.ok(summary);
    }

    private static String mapKycDocType(TenantDocument.DocumentType dt) {
        if (dt == null) return "AADHAAR";
        return switch (dt) {
            case PAN_CARD -> "PAN";
            case OWNER_NOC, UTILITY_BILL -> "RENTAL_AGREEMENT";
            default -> dt.name();
        };
    }

    private static String mapKycDocStatus(TenantDocument.VerificationStatus st) {
        if (st == null) return "PENDING";
        return switch (st) {
            case APPROVED -> "VERIFIED";
            case REJECTED -> "REJECTED";
            case EXPIRED -> "EXPIRED";
            default -> "PENDING";
        };
    }

    @GetMapping("/tenants/kyc")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getTenantsKyc(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<TenantRecord> tenants = tenantRecordRepository.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId());
        if (tenants.isEmpty()) {
            return ResponseEntity.ok(paged(List.of(), page, size));
        }
        Map<Long, TenantRecord> byId = tenants.stream().collect(Collectors.toMap(TenantRecord::getId, t -> t));
        List<TenantDocument> docs = tenantDocumentRepository.findByTenantRecordIdIn(new ArrayList<>(byId.keySet()));

        List<Map<String, Object>> mapped = docs.stream().map(doc -> {
            TenantRecord tr = byId.get(doc.getTenantRecordId());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", String.valueOf(doc.getId()));
            row.put("tenantId", String.valueOf(doc.getTenantRecordId()));
            row.put("tenantName", tr != null && tr.getTenantName() != null ? tr.getTenantName() : "Tenant #" + doc.getTenantRecordId());
            row.put("unitNumber", tr != null && tr.getFlatNumber() != null ? tr.getFlatNumber() : "N/A");
            row.put("docType", mapKycDocType(doc.getDocumentType()));
            row.put("status", mapKycDocStatus(doc.getVerificationStatus()));
            row.put("documentNumber", doc.getOriginalFileName());
            row.put("verifiedAt", doc.getVerifiedAt() != null ? doc.getVerifiedAt().toLocalDate().toString() : null);
            row.put("expiryDate", doc.getDocumentExpiryDate() != null ? doc.getDocumentExpiryDate().toString() : null);
            row.put("notes", doc.getVerifierRemarks());
            return row;
        }).toList();
        return ResponseEntity.ok(paged(mapped, page, size));
    }

    @GetMapping("/tenants/kyc/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<?> getTenantsKycSummary(@AuthenticationPrincipal UserPrincipal principal) {
        AppUser user = loggedInUserService.resolve(principal);
        List<TenantRecord> tenants = tenantRecordRepository.findByCommunityIdOrderByCreatedAtDesc(user.getCommunity().getId());
        long verified = tenants.stream().filter(t -> t.getKycStatus() == TenantRecord.KycStatus.APPROVED).count();
        long expired = tenants.stream().filter(t -> t.getKycStatus() == TenantRecord.KycStatus.EXPIRED).count();
        long rejected = tenants.stream().filter(t -> t.getKycStatus() == TenantRecord.KycStatus.REJECTED).count();
        long pending = Math.max(0, tenants.size() - verified - expired - rejected);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("totalTenants", tenants.size());
        summary.put("fullyVerified", verified);
        summary.put("pendingKyc", pending);
        summary.put("kycCompleted", verified);
        summary.put("kycPending", pending);
        summary.put("kycRejected", rejected);
        summary.put("expiredDocs", expired);
        return ResponseEntity.ok(summary);
    }
}
