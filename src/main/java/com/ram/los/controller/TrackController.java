package com.ram.los.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.dto.ReasonRequest;
import com.ram.los.dto.SaveFormRequest;
import com.ram.los.dto.TrackResponse;
import com.ram.los.enums.TrackStatus;
import com.ram.los.security.CurrentUser;
import com.ram.los.service.TrackService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/tracks/{trackId}")
@RequiredArgsConstructor
public class TrackController {

    private final TrackService tracks;

    /** Save a draft of, or submit, the open step of a track. */
    @PutMapping("/steps/{stepKey}")
    public TrackResponse saveStep(@AuthenticationPrincipal Jwt jwt, @PathVariable Long trackId,
                                  @PathVariable String stepKey, @RequestBody SaveFormRequest req) {
        return tracks.saveStep(trackId, stepKey, req.data(), req.submit(), CurrentUser.from(jwt));
    }

    /** Start a failed track again from its first step. */
    @PostMapping("/reopen")
    public TrackResponse reopen(@AuthenticationPrincipal Jwt jwt, @PathVariable Long trackId,
                                @Valid @RequestBody ReasonRequest req) {
        return tracks.reopen(trackId, req.reason(), CurrentUser.from(jwt));
    }

    /** Clear or fail a track that has no steps. */
    @PatchMapping
    public TrackResponse setStatus(@AuthenticationPrincipal Jwt jwt, @PathVariable Long trackId,
                                   @RequestParam TrackStatus status) {
        return tracks.setStatus(trackId, status, CurrentUser.from(jwt));
    }
}