package com.example.busbooking.catalogue.internal.web;

import com.example.busbooking.catalogue.internal.application.LocationService;
import com.example.busbooking.catalogue.internal.domain.Location;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

@RestController
@RequestMapping("/api/locations")
public class LocationController {
    private final LocationService service;
    private final LocationDtoMapper mapper;
    private final ObjectMapper json;
    private volatile Representation unfiltered;

    public LocationController(LocationService service, LocationDtoMapper mapper, ObjectMapper json) {
        this.service = service;
        this.mapper = mapper;
        this.json = json;
    }

    @GetMapping
    @Operation(summary = "List locations for trip search", parameters = @Parameter(
            name = "If-None-Match", in = ParameterIn.HEADER, schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "200", description = "Matching locations", useReturnTypeSchema = true,
            headers = @Header(name = "ETag", schema = @Schema(type = "string")))
    @ApiResponse(responseCode = "304", description = "Locations unchanged", content = @Content,
            headers = @Header(name = "ETag", schema = @Schema(type = "string")))
    public ResponseEntity<List<LocationResponse>> list(@RequestParam(required = false) String q) {
        var source = service.publicSearch(q);
        // Always consult Catalogue first. Reuse a representation only for the same immutable snapshot.
        boolean fullList = q == null || q.isBlank();
        var view = fullList ? unfiltered : null;
        if (view == null || view.source() != source) {
            var body = source.stream().map(mapper::toResponse).toList();
            view = new Representation(source, body, etag(body));
            if (fullList) unfiltered = view;
        }
        // Spring MVC handles If-None-Match, including multiple validators and weak comparison.
        return ResponseEntity.ok().cacheControl(CacheControl.noCache().cachePrivate())
                .eTag(view.etag()).body(view.body());
    }

    private String etag(List<LocationResponse> body) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(body));
            return "W/\"" + HexFormat.of().formatHex(digest) + "\"";
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private record Representation(List<Location> source, List<LocationResponse> body, String etag) { }
}
