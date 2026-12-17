package ma.shs.api.messaging;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Corps accepté par POST /conversations/{id}/messages. */
public record SendMessageRequest(
        @NotBlank(message = "Le contenu ne peut pas être vide")
        @Size(max = 2000, message = "2000 caractères maximum")
        String content) {
}