package ma.shs.api.booking;

import jakarta.validation.Valid;
import java.util.UUID;
import ma.shs.api.common.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;


/** Routes du tag « bookings » de docs/openapi.yaml côté locataire. */
@RestController
public class BookingController {

    private final BookingService service;

    public BookingController(BookingService service) {
        this.service = service;
    }

    @PostMapping("/listings/{id}/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    public BookingDto create(Authentication auth,
                             @PathVariable("id") UUID listingId,
                             @Valid @RequestBody BookingRequest request) {
        return service.create(CurrentUser.id(auth), listingId, request);
    }

    @GetMapping("/bookings/{id}")
    public BookingDto get(Authentication auth, @PathVariable("id") UUID bookingId) {
        return service.get(CurrentUser.id(auth), bookingId);
    }

    @GetMapping("/me/bookings")
    public List<BookingDto> listMine(Authentication auth, @RequestParam("scope") String scope) {
        return service.listMine(CurrentUser.id(auth), scope);
    }

    @PostMapping("/bookings/{id}/cancel")
    public BookingDto cancel(Authentication auth, @PathVariable("id") UUID bookingId) {
        return service.cancel(CurrentUser.id(auth), bookingId);
    }

        @GetMapping("/me/booking-requests")
    public List<BookingDto> listRequests(Authentication auth) {
        return service.listRequests(CurrentUser.id(auth));
    }

    @PostMapping("/bookings/{id}/accept")
    public BookingDto accept(Authentication auth, @PathVariable("id") UUID bookingId) {
        return service.accept(CurrentUser.id(auth), bookingId);
    }

    @PostMapping("/bookings/{id}/refuse")
    public BookingDto refuse(Authentication auth, @PathVariable("id") UUID bookingId) {
        return service.refuse(CurrentUser.id(auth), bookingId);
    }

}