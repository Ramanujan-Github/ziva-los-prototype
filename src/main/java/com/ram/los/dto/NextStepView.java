package com.ram.los.dto;

import java.util.List;

import com.ram.los.enums.Role;

/** What a file is waiting for. 'automatic': it moves on by itself once 'blockers' is empty. */
public record NextStepView(boolean automatic, Role waitingOn, List<String> blockers) {}
