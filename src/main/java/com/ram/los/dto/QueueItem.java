package com.ram.los.dto;

import java.util.List;

import com.ram.los.enums.Role;

/** A file in the work queue: who it is waiting on, and whether any of its tracks are overdue (R3). */
public record QueueItem(
        ApplicationResponse application,
        Role stageOwner,             // who must act on the current stage
        List<Role> trackOwners,      // who must act on open tracks
        boolean myTurn,              // something on this file is waiting on the user's role
        int openTracks,
        int overdueTracks,
        long maxDaysOverdue) {}
