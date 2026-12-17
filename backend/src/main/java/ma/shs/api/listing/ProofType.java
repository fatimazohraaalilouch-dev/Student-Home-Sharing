package ma.shs.api.listing;

import ma.shs.api.common.ApiException;

/** Types de justificatif acceptés (components/schemas/ProofType de docs/openapi.yaml). */
enum ProofType {
    TITLE_DEED, PURCHASE_CONTRACT, LEASE_WITH_SUBLET_AUTH, POWER_OF_ATTORNEY;

    /** 400 VALIDATION_ERROR (champ documentType) si la valeur est absente ou inconnue. */
    static ProofType parse(String value) {
        if (value != null) {
            for (ProofType type : values()) {
                if (type.name().equals(value)) {
                    return type;
                }
            }
        }
        throw ApiException.validation("documentType", "type de document inconnu");
    }
}
