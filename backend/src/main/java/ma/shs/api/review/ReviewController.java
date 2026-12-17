package ma.shs.api.review;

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

/** Avis et signalements (docs/openapi.yaml : /bookings/{id}/review, /listings/{id}/reviews et /reports). */
@RestController
public class ReviewController {

    private final ReviewService service;

    public ReviewController(ReviewService service) {
        this.service = service;
    }

    @PostMapping("/bookings/{id}/review")
    @ResponseStatus(HttpStatus.CREATED)
    public ReviewDto review(Authentication auth, @PathVariable("id") UUID bookingId,
                            @Valid @RequestBody ReviewRequest request) {
        return service.create(CurrentUser.id(auth), bookingId, request);
    }

    @GetMapping("/listings/{id}/reviews")
    public List<ReviewDto> reviews(@PathVariable("id") UUID listingId,
                                   @RequestParam(name = "page", defaultValue = "0") int page,
                                   @RequestParam(name = "size", defaultValue = "20") int size) {
        return service.list(listingId, page, size);
    }

    @PostMapping("/listings/{id}/reports")
    @ResponseStatus(HttpStatus.CREATED)
    public void report(Authentication auth, @PathVariable("id") UUID listingId,
                       @Valid @RequestBody ReportRequest request) {
        service.report(CurrentUser.id(auth), listingId, request);
    }
}
