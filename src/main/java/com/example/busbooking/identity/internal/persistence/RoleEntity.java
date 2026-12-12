package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.domain.RoleName;
import jakarta.persistence.*;

@Entity
@Table(name = "roles")
public class RoleEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, unique = true, length = 30)
    private RoleName name;

    protected RoleEntity() { }

    public RoleEntity(Long id, RoleName name) {
        this.id = id;
        this.name = name;
    }

    public Long getId() { return id; }
    public RoleName getName() { return name; }
}
