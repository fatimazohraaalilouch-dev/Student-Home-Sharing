package ma.shs.api.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.util.List;
import ma.shs.api.messaging.MessageRiskAnalyzer.ListingContext;
import org.junit.jupiter.api.Test;

/**
 * Règles de signaux d'alerte : pour chaque règle, au moins 3 exemples positifs et 2 faux positifs évités,
 * en français, arabe et anglais. Un signal est une alerte, pas une conclusion : en cas de doute, pas de signal.
 */
class MessageRiskAnalyzerTest {

    /** Propriétaire, loyer 2500, aucune réservation acceptée. */
    private static final ListingContext OWNER = new ListingContext(new BigDecimal("2500.00"), false, true);
    private static final ListingContext OWNER_BOOKED = new ListingContext(new BigDecimal("2500.00"), true, true);
    private static final ListingContext TENANT = new ListingContext(new BigDecimal("2500.00"), false, false);

    private static List<MessageFlag> flags(String message) {
        return MessageRiskAnalyzer.analyze(message, OWNER);
    }

    private static void assertFlagged(MessageFlag flag, String message) {
        assertTrue(flags(message).contains(flag), () -> flag + " attendu pour : " + message + " → " + flags(message));
    }

    private static void assertNotFlagged(MessageFlag flag, String message) {
        assertFalse(flags(message).contains(flag), () -> flag + " inattendu pour : " + message);
    }

    // ---------- DEPOSIT_BEFORE_VISIT ----------

    @Test
    void depositBeforeVisit_detectsMoneyRequestsWithoutAcceptedBooking() {
        assertFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Il faut verser un acompte pour garder l'appartement.");
        assertFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Merci de virer la CAUTION avant de venir.");
        assertFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Envoyez-moi une avance de 1000 DH pour réserver");
        assertFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Please pay a deposit to hold the room.");
        assertFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "You must send the security deposit first");
        assertFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "يجب دفع عربون لحجز الشقة");
        assertFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "المرجو تحويل مبلغ الحجز اليوم");
    }

    @Test
    void depositBeforeVisit_avoidsFalsePositives() {
        // Questions ou informations, pas de demande de paiement
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Quel est le montant de la caution ?");
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "La visite est possible samedi à 15h.");
        // Paiement plus tard ou via l'application
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "La caution se paie à la signature du bail.");
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "I will pay the deposit after the visit.");
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Vous pouvez payer la réservation sur la plateforme.");
        // Négation
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Pas d'acompte demandé avant la visite.");
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "Don't pay any deposit before you visit.");
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "لا تدفع عربون قبل الزيارة");
        assertNotFlagged(MessageFlag.DEPOSIT_BEFORE_VISIT, "الزيارة يوم السبت إن شاء الله");
    }

    @Test
    void depositBeforeVisit_notRaisedOnceABookingIsAcceptedOrForTenantMessages() {
        String ask = "Merci de verser l'acompte.";
        assertTrue(MessageRiskAnalyzer.analyze(ask, OWNER).contains(MessageFlag.DEPOSIT_BEFORE_VISIT));
        assertTrue(MessageRiskAnalyzer.analyze(ask, OWNER_BOOKED).isEmpty());
        assertTrue(MessageRiskAnalyzer.analyze(ask, TENANT).isEmpty());
    }

    // ---------- PAYMENT_OFF_PLATFORM ----------

    @Test
    void paymentOffPlatform_detectsPaymentsOutsideTheApp() {
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Envoie-moi l'argent par Western Union.");
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Je préfère être payé en espèces.");
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Voici mon RIB pour le premier loyer");
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Paiement hors plateforme, c'est plus simple");
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Just pay me by PayPal, outside the app.");
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Cash only please");
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "ابعث الحوالة قبل الوصول");
        assertFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "الدفع خارج المنصة أسهل");
    }

    @Test
    void paymentOffPlatform_avoidsFalsePositives() {
        assertNotFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Tout se paie sur la plateforme, jamais en cash.");
        assertNotFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Pas de mandat cash ni de Western Union, merci.");
        assertNotFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Everything is paid through the app, no cash please.");
        assertNotFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Je n'ai pas de RIB à vous donner, tout passe par l'application.");
        assertNotFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "لا تدفع نقدا، الدفع عبر التطبيق");
        assertNotFlagged(MessageFlag.PAYMENT_OFF_PLATFORM, "Le studio est calme et lumineux.");
    }

    @Test
    void paymentOffPlatform_alsoRaisedForTenantMessages() {
        assertTrue(MessageRiskAnalyzer.analyze("Je paie en espèces ?", TENANT)
                .contains(MessageFlag.PAYMENT_OFF_PLATFORM));
    }

    // ---------- PRESSURE ----------

    @Test
    void pressure_detectsUrgency() {
        assertFlagged(MessageFlag.PRESSURE, "C'est urgent, il faut décider maintenant.");
        assertFlagged(MessageFlag.PRESSURE, "Dernière chance, plusieurs personnes sont intéressées.");
        assertFlagged(MessageFlag.PRESSURE, "Confirmez avant ce soir sinon je le donne.");
        assertFlagged(MessageFlag.PRESSURE, "Réservez vite !");
        assertFlagged(MessageFlag.PRESSURE, "Last chance! Several people are interested.");
        assertFlagged(MessageFlag.PRESSURE, "You need to decide today, before tonight.");
        assertFlagged(MessageFlag.PRESSURE, "عاجل، اليوم فقط");
        assertFlagged(MessageFlag.PRESSURE, "هناك عدة أشخاص مهتمين، أخر فرصة");
    }

    @Test
    void pressure_avoidsFalsePositives() {
        assertNotFlagged(MessageFlag.PRESSURE, "Pas d'urgence, prenez votre temps.");
        assertNotFlagged(MessageFlag.PRESSURE, "Je suis disponible aujourd'hui pour une visite.");
        assertNotFlagged(MessageFlag.PRESSURE, "En cas d'urgence, appelez le gardien.");
        assertNotFlagged(MessageFlag.PRESSURE, "No rush, take your time.");
        assertNotFlagged(MessageFlag.PRESSURE, "I can answer quickly if you have questions.");
        assertNotFlagged(MessageFlag.PRESSURE, "ليس هناك أي شيء عاجل");
        assertNotFlagged(MessageFlag.PRESSURE, "تفضل بالزيارة متى شئت");
    }

    // ---------- PRICE_CHANGE (loyer de l'annonce : 2500) ----------

    @Test
    void priceChange_detectsAmountDifferingByMoreThanFivePercent() {
        assertFlagged(MessageFlag.PRICE_CHANGE, "Finalement le loyer sera de 3000 DH par mois.");
        assertFlagged(MessageFlag.PRICE_CHANGE, "Le prix est maintenant 2 800 MAD.");
        assertFlagged(MessageFlag.PRICE_CHANGE, "Rent is now 3.200 dh per month");
        assertFlagged(MessageFlag.PRICE_CHANGE, "The monthly price is 2000 MAD, not what was listed.");
        assertFlagged(MessageFlag.PRICE_CHANGE, "الإيجار الآن 3200 درهم");
        assertFlagged(MessageFlag.PRICE_CHANGE, "السعر الشهري ٣٠٠٠ درهم");
    }

    @Test
    void priceChange_avoidsFalsePositives() {
        assertNotFlagged(MessageFlag.PRICE_CHANGE, "Le loyer est de 2500 DH par mois.");
        assertNotFlagged(MessageFlag.PRICE_CHANGE, "Le loyer est de 2 550 DH.");
        assertNotFlagged(MessageFlag.PRICE_CHANGE, "La caution est de 5000 DH.");
        assertNotFlagged(MessageFlag.PRICE_CHANGE, "Charges : 200 DH par mois.");
        assertNotFlagged(MessageFlag.PRICE_CHANGE, "Rent is 2500 MAD as listed.");
        assertNotFlagged(MessageFlag.PRICE_CHANGE, "الإيجار 2500 درهم كما في الإعلان");
        assertNotFlagged(MessageFlag.PRICE_CHANGE, "Le tarif étudiant est-il possible ? Je visite demain.");
    }

    @Test
    void priceChange_ignoredWithoutListingPriceOrForTenantMessages() {
        String message = "Le loyer sera de 3000 DH par mois.";
        assertTrue(MessageRiskAnalyzer.analyze(message, new ListingContext(null, false, true)).isEmpty());
        assertTrue(MessageRiskAnalyzer.analyze(message, TENANT).isEmpty());
    }

    // ---------- Général ----------

    @Test
    void normalMessagesAndEmptyInputsRaiseNothing() {
        assertTrue(flags("Bonjour, le studio est-il toujours disponible ?").isEmpty());
        assertTrue(flags("Hello, can I visit on Saturday?").isEmpty());
        assertTrue(flags("السلام عليكم، هل الشقة متاحة؟").isEmpty());
        assertTrue(flags("   ").isEmpty());
        assertTrue(MessageRiskAnalyzer.analyze(null, OWNER).isEmpty());
        assertTrue(MessageRiskAnalyzer.analyze("urgent acompte cash", null).contains(MessageFlag.PAYMENT_OFF_PLATFORM));
    }

    @Test
    void severalFlagsAreReturnedOnceEachInEnumOrder() {
        List<MessageFlag> result = flags("Urgent ! Verse un acompte, le reste en espèces. Le loyer passe à 3000 DH par mois.");
        assertEquals(List.of(MessageFlag.DEPOSIT_BEFORE_VISIT, MessageFlag.PAYMENT_OFF_PLATFORM,
                MessageFlag.PRESSURE, MessageFlag.PRICE_CHANGE), result);
    }

    @Test
    void accentsCaseAndArabicDigitsAreNormalized() {
        assertEquals("acompte reserve", MessageRiskAnalyzer.normalize("  ACOMPTE   Réservé "));
        assertEquals(new BigDecimal("1800"), MessageRiskAnalyzer.parseAmount("1 800"));
        assertEquals(new BigDecimal("1800"), MessageRiskAnalyzer.parseAmount("1.800"));
        assertEquals(new BigDecimal("1800.50"), MessageRiskAnalyzer.parseAmount("1,800.50"));
        assertEquals(new BigDecimal("2500.5"), MessageRiskAnalyzer.parseAmount("2500,5"));
    }
}
