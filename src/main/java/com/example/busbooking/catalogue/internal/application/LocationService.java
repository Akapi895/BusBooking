package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.catalogue.internal.domain.DuplicateLocationException;
import com.example.busbooking.catalogue.internal.domain.Location;
import com.example.busbooking.catalogue.internal.port.LocationRepository;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;

@Service
public class LocationService {
    private final LocationRepository locations;
    private final CatalogueSnapshot snapshot;
    private final AuditRecorder audit;

    public LocationService(LocationRepository locations, CatalogueSnapshot snapshot, AuditRecorder audit) {
        this.locations = locations;
        this.snapshot = snapshot;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<Location> search(String query) {
        String normalizedQuery = normalizeQuery(query);
        return locations.search(normalizedQuery);
    }

    /** No transaction on cache hits. Keep PostgreSQL text matching and ordering for filtered requests. */
    public List<Location> publicSearch(String query) {
        String normalized = normalizeQuery(query);
        if (!normalized.isEmpty()) return locations.search(normalized);
        return snapshot.publicLocations().orElseGet(() -> locations.search(""));
    }

    @Transactional
    public Location create(SaveLocationCommand command) {
        Location location = normalize(command, null);
        requireUnique(location, null);
        snapshot.invalidateLocationsAfterCommit();
        Location saved = locations.save(location);
        audit.record(AuditEvent.succeeded("location.created", "location", saved.id()));
        return saved;
    }

    @Transactional
    public Location update(Long locationId, SaveLocationCommand command) {
        if (locationId == null || locationId <= 0) {
            throw new ResourceNotFoundException("Location not found with id: " + locationId);
        }
        locations.findById(locationId)
                .orElseThrow(() -> new ResourceNotFoundException("Location not found with id: " + locationId));
        Location location = normalize(command, locationId);
        requireUnique(location, locationId);
        snapshot.invalidateLocationsAfterCommit();
        Location saved = locations.save(location);
        audit.record(AuditEvent.succeeded("location.updated", "location", locationId));
        return saved;
    }

    private void requireUnique(Location location, Long excludedId) {
        if (locations.existsByIdentity(location.name(), location.province(), location.address(), excludedId)) {
            throw new DuplicateLocationException();
        }
    }

    private Location normalize(SaveLocationCommand command, Long id) {
        if (command == null) {
            throw new BusinessException("Location data is required");
        }
        String name = normalizeRequired(command.name(), "name", 100);
        String province = normalizeRequired(command.province(), "province", 100);
        String address = normalizeRequired(command.address(), "address", 255);
        return new Location(id, name, province, address);
    }

    private String normalizeQuery(String query) {
        if (query == null || query.isBlank()) return "";
        String normalized = normalizeWhitespace(query);
        if (normalized.length() > 100) {
            throw new BusinessException("Location search query must not exceed 100 characters");
        }
        return normalized;
    }

    private String normalizeRequired(String value, String field, int maxLength) {
        if (value == null) throw new BusinessException(field + " is required");
        String normalized = normalizeWhitespace(value);
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new BusinessException(field + " must contain between 1 and " + maxLength + " characters");
        }
        return normalized;
    }

    private String normalizeWhitespace(String value) {
        return value.strip().replaceAll("\\s+", " ");
    }
}
