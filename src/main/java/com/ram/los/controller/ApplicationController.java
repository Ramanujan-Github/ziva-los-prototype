package com.ram.los.controller;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.ram.los.entity.Application;
import com.ram.los.repository.ApplicationRepository;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/applications")
@RequiredArgsConstructor
public class ApplicationController {

    private final ApplicationRepository repo;

    @PostMapping
    public Application create(@RequestBody Application app) {
        app.setCurrentStage("LEAD");
        app.setStatus("ACTIVE");
        return repo.save(app);
    }

    @GetMapping
    public List<Application> all() {
        return repo.findAll();
    }
}