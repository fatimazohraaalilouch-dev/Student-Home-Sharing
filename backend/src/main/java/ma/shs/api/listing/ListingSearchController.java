package ma.shs.api.listing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import ma.shs.api.common.CurrentUser;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** GET /listings/search (tag « tenant » de docs/openapi.yaml). */
@RestController
public class ListingSearchController {

    private final ListingSearchService service;

    public ListingSearchController(ListingSearchService service) {
        this.service = service;
    }

    @GetMapping("/listings/search")
    public SearchResultDto search(
            Authentication auth,
            @RequestParam(name = "budgetMin", required = false) BigDecimal budgetMin,
            @RequestParam(name = "budgetMax", required = false) BigDecimal budgetMax,
            @RequestParam(name = "maxDistanceKm", required = false) BigDecimal maxDistanceKm,
            @RequestParam(name = "type", required = false) List<String> type,
            @RequestParam(name = "amenities", required = false) List<String> amenities,
            @RequestParam(name = "furnished", required = false) Boolean furnished,
            @RequestParam(name = "availableFrom", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate availableFrom,
            @RequestParam(name = "sort", required = false, defaultValue = "COMPATIBILITY") String sort,
            @RequestParam(name = "bbox", required = false) String bbox,
            @RequestParam(name = "page", required = false, defaultValue = "0") int page,
            @RequestParam(name = "size", required = false, defaultValue = "20") int size) {
        return service.search(CurrentUser.id(auth), new ListingSearchCriteria(
                budgetMin, budgetMax, maxDistanceKm, type, amenities, furnished,
                availableFrom, sort, bbox, page, size));
    }
}
