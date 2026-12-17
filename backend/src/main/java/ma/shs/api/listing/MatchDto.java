package ma.shs.api.listing;

import java.util.List;

/** Schéma Match de docs/openapi.yaml : compatibilité avec le profil, et raisons lisibles. */
public record MatchDto(int compatibilityPercent, List<String> strengths, List<String> cautions) {
}
