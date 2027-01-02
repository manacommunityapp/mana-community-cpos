package com.manacommunity.api.tenancy.service;

import com.manacommunity.api.tenancy.entity.TenantRecord;
import com.manacommunity.common.user.model.AppUser;
import com.manacommunity.common.user.repository.AppUserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;

/** What is still owed before a tenant's flat can be cleared: the flat's bills and the tenant's own. */
@Slf4j
@Component
@RequiredArgsConstructor
public class TenantDuesCalculator {

    private final AppUserRepository userRepository;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    public BigDecimal outstanding(TenantRecord tenant) {
        if (jdbcTemplate == null || tenant == null || tenant.getCommunityId() == null) {
            return BigDecimal.ZERO;
        }
        Map<Long, BigDecimal> unpaid = new LinkedHashMap<>();
        Set<String> labels = flatLabels(tenant.getTowerName(), tenant.getFlatNumber());
        if (!labels.isEmpty()) {
            try {
                String placeholders = String.join(",", Collections.nCopies(labels.size(), "?"));
                List<Object> params = new ArrayList<>();
                params.add(tenant.getCommunityId());
                params.addAll(labels);
                String sql = "SELECT DISTINCT i.id, COALESCE(i.total_amount, 0) AS amt " +
                        "FROM billing_run_line_item l " +
                        "JOIN invoice i ON i.id = l.invoice_id " +
                        "WHERE i.community_id = ? AND i.status IN ('PENDING','OVERDUE','PARTIALLY_PAID') " +
                        "AND UPPER(COALESCE(l.flat_number, '')) IN (" + placeholders + ")";
                jdbcTemplate.query(sql, rs -> {
                    unpaid.put(rs.getLong("id"), rs.getBigDecimal("amt"));
                }, params.toArray());
            } catch (Exception ex) {
                log.debug("Flat line-item dues lookup skipped: {}", ex.getMessage());
            }
        }
        account(tenant).ifPresent(user -> {
            try {
                String sql = "SELECT id, COALESCE(total_amount, 0) AS amt FROM invoice " +
                        "WHERE community_id = ? AND resident_id = ? AND status IN ('PENDING','OVERDUE','PARTIALLY_PAID')";
                jdbcTemplate.query(sql, rs -> {
                    unpaid.put(rs.getLong("id"), rs.getBigDecimal("amt"));
                }, tenant.getCommunityId(), user.getId());
            } catch (Exception ex) {
                log.debug("Resident invoice dues lookup skipped: {}", ex.getMessage());
            }
        });
        return unpaid.values().stream()
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private Optional<AppUser> account(TenantRecord tenant) {
        Optional<AppUser> byPhone = tenant.getTenantPhone() == null ? Optional.empty()
                : userRepository.findByPhone(tenant.getTenantPhone());
        if (byPhone.isPresent() || tenant.getTenantEmail() == null) {
            return byPhone;
        }
        return userRepository.findByEmail(tenant.getTenantEmail());
    }

    static Set<String> flatLabels(String towerName, String flatNumber) {
        Set<String> labels = new LinkedHashSet<>();
        if (flatNumber == null || flatNumber.isBlank()) {
            return labels;
        }
        String flat = flatNumber.trim().toUpperCase();
        String tower = towerName == null ? "" : towerName.trim().toUpperCase();
        if (flat.contains("-") || tower.isEmpty()) {
            labels.add(flat);
        }
        if (!tower.isEmpty() && !flat.contains("-")) {
            labels.add(tower + "-" + flat);
            labels.add(tower.substring(tower.lastIndexOf(' ') + 1) + "-" + flat);
        }
        return labels;
    }
}
