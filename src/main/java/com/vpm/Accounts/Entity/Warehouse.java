package com.vpm.Accounts.Entity;

import com.vpm.Accounts.security.TenantEntityListener;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.hibernate.annotations.TenantId;

@Entity
@Table(name = "inventory_warehouses", uniqueConstraints = {
        @UniqueConstraint(name = "uk_inventory_warehouse_tenant_code", columnNames = {"tenant_id", "code"}),
        @UniqueConstraint(name = "uk_inventory_warehouse_tenant_name", columnNames = {"tenant_id", "name"})
})
@EntityListeners(TenantEntityListener.class)
public class Warehouse {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(nullable = false, length = 40)
    private String code;

    @Column(length = 500)
    private String address;

    @Column(name = "is_default", nullable = false)
    private boolean defaultWarehouse;

    @Column(nullable = false)
    private boolean active = true;

    @TenantId
    @Column(name = "tenant_id", nullable = false, updatable = false)
    private Long tenantId;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }
    public boolean isDefaultWarehouse() { return defaultWarehouse; }
    public void setDefaultWarehouse(boolean defaultWarehouse) { this.defaultWarehouse = defaultWarehouse; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public Long getTenantId() { return tenantId; }
    public void setTenantId(Long tenantId) { this.tenantId = tenantId; }
}
