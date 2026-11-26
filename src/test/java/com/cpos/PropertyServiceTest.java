package com.cpos;

import com.cpos.application.property.PropertyService;
import com.cpos.domain.common.CommunityUuidBridge;
import com.cpos.domain.property.model.Property;
import com.cpos.domain.property.repository.PropertyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PropertyServiceTest {

    @Mock
    private PropertyRepository propertyRepository;

    @InjectMocks
    private PropertyService propertyService;

    private UUID tenantId;
    private UUID communityId;
    private Property property;

    @BeforeEach
    void setUp() {
        tenantId = CommunityUuidBridge.toUuid(100L);
        communityId = UUID.randomUUID();
        property = Property.builder()
                .communityId(communityId)
                .unitNumber("101")
                .floorNumber(1)
                .carpetArea(new BigDecimal("1200.00"))
                .superBuiltUpArea(new BigDecimal("1500.00"))
                .propertyTypeCode("RESIDENTIAL")
                .occupancyStatus("VACANT")
                .currentMarketValue(new BigDecimal("7500000.00"))
                .build();
        property.setTenantId(tenantId);
    }

    @Test
    void testCreateProperty() {
        when(propertyRepository.save(any(Property.class))).thenAnswer(invocation -> invocation.getArgument(0));

        Property created = propertyService.createProperty(property);

        assertNotNull(created);
        assertNotNull(created.getPropertyCode());
        assertTrue(created.getPropertyCode().startsWith("CPOS-"));
        assertEquals("ACTIVE", created.getPropertyStatus());
        assertEquals("VACANT", created.getOccupancyStatus());
        verify(propertyRepository).save(property);
    }

    @Test
    void testGetPropertyByCode() {
        property.setPropertyCode("CPOS-TEST-101");
        when(propertyRepository.findByPropertyCodeAndIsDeletedFalse("CPOS-TEST-101"))
                .thenReturn(Optional.of(property));

        Property found = propertyService.getByCode("CPOS-TEST-101");

        assertNotNull(found);
        assertEquals("101", found.getUnitNumber());
    }

    @Test
    void testUpdateOccupancyStatus() {
        UUID id = UUID.randomUUID();
        when(propertyRepository.findById(id)).thenReturn(Optional.of(property));
        when(propertyRepository.save(any(Property.class))).thenReturn(property);

        Property updated = propertyService.updateOccupancyStatus(id, "OWNER_OCCUPIED");

        assertNotNull(updated);
        assertEquals("OWNER_OCCUPIED", updated.getOccupancyStatus());
        verify(propertyRepository).save(property);
    }

    @Test
    void testCommunityUuidBridgeDeterministic() {
        UUID u1 = CommunityUuidBridge.toUuid(42L);
        UUID u2 = CommunityUuidBridge.toUuid(42L);
        assertEquals(u1, u2);
    }
}
