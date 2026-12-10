package com.kaushaindra.nexusqueue.api;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.springframework.data.repository.Repository;
import java.util.Optional;
import java.util.UUID;

interface AccountRepository extends Repository<AccountEntity, UUID> {
    Optional<AccountEntity> findById(UUID id);
    Optional<AccountEntity> findByIdAndEnabledTrue(UUID id);
}

@Entity
@Table(name = "users")
class AccountEntity {
    @Id
    private UUID id;
    private String name;
    private String email;
    private String role;
    private boolean enabled;

    protected AccountEntity() {}

    UUID id() { return id; }
    String name() { return name; }
    String email() { return email; }
    String role() { return role; }
}
