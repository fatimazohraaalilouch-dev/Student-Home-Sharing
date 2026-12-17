package ma.shs.api.messaging;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import ma.shs.api.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Routes du tag messaging de docs/openapi.yaml. */
@RestController
public class MessagingController {

    private final MessagingService service;

    public MessagingController(MessagingService service) {
        this.service = service;
    }

    @PostMapping("/listings/{id}/conversations")
    public ConversationDto open(Authentication auth, @PathVariable("id") UUID listingId) {
        return service.open(CurrentUser.id(auth), listingId);
    }

    @GetMapping("/conversations")
    public List<ConversationDto> list(Authentication auth) {
        return service.list(CurrentUser.id(auth));
    }

    @GetMapping("/conversations/{id}/messages")
    public MessagePageDto messages(Authentication auth,
                                   @PathVariable("id") UUID conversationId,
                                   @RequestParam(value = "cursor", required = false) String cursor,
                                   @RequestParam(value = "size", defaultValue = "30") int size) {
        return service.messages(CurrentUser.id(auth), conversationId, cursor, size);
    }

    @PostMapping("/conversations/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    public MessageDto send(Authentication auth,
                           @PathVariable("id") UUID conversationId,
                           @Valid @RequestBody SendMessageRequest request) {
        return service.send(CurrentUser.id(auth), conversationId, request);
    }

    @PostMapping("/conversations/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(Authentication auth, @PathVariable("id") UUID conversationId) {
        service.markRead(CurrentUser.id(auth), conversationId);
    }
}