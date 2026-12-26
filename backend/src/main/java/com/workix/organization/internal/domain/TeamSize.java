package com.workix.organization.internal.domain;

import java.util.UUID;

/** How many people are in a team now. */
public record TeamSize(UUID teamId, long members) {
}
