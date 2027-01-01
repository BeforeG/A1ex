package io.a1ex.common.model;

import java.time.Instant;

public record UserProfileTrait(
        String id,
        TraitCategory category,
        String traitKey,
        String traitValue,
        double confidence,
        int evidenceCount,
        boolean userVerified,
        Instant updatedAt) {
}
