package ma.shs.api.messaging;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Signaux d'alerte d'un message, calculés par des RÈGLES EXPLICITES (mots-clés et motifs en français, arabe et
 * anglais). Jamais de LLM, jamais de service externe : la classe est pure, sans accès à la base ni aux journaux.
 *
 * <p>Principe de prudence : mieux vaut manquer un signal que d'accuser à tort. Une expression niée dans la même
 * phrase (« jamais de cash », « pas d'acompte », « لا تدفع خارج المنصة ») ne déclenche rien. Un signal est une
 * alerte à vérifier, pas une conclusion.
 */
public final class MessageRiskAnalyzer {

    /**
     * Ce que les règles savent de la conversation.
     *
     * @param monthlyPrice             prix mensuel de l'annonce (peut être null)
     * @param tenantHasAcceptedBooking vrai si CE locataire a une réservation acceptée (ou terminée) sur CETTE annonce
     * @param senderIsOwner            vrai si le message vient du propriétaire
     */
    public record ListingContext(BigDecimal monthlyPrice, boolean tenantHasAcceptedBooking, boolean senderIsOwner) {
    }

    private static final int NEGATION_WINDOW = 30;
    private static final int PROXIMITY = 40;
    private static final BigDecimal PRICE_TOLERANCE = new BigDecimal("0.05");
    private static final BigDecimal MIN_RENT_RATIO = new BigDecimal("0.5");
    private static final BigDecimal MAX_RENT_RATIO = new BigDecimal("2.0");

    // ---------- négation (devant une expression, dans la même phrase) ----------

    private static final Pattern NEGATION = p(
            "\\b(pas|jamais|aucun|aucune|sans|rien|non|no|not|never|without|dont|don t|cannot|cant|can t|"
                    + "wont|won t|do not)\\b"
                    + "|(?<![\\u0621-\\u064a])(لا|ليس|ليست|بدون|دون|لن|ما)(?![\\u0621-\\u064a])");

    // ---------- DEPOSIT_BEFORE_VISIT ----------

    /** Mots qui désignent à eux seuls une demande d'argent. */
    private static final Pattern DEPOSIT_STRONG = p(
            "\\bacomptes?\\b|\\barrhes\\b|\\bdown payment\\b|\\b(holding|reservation|booking) fee\\b|عربون");

    /** Verbes qui demandent de payer (\\b seulement autour des mots latins : \\b n'est pas fiable en arabe). */
    private static final String PAY_VERB = "(?:\\b(?:verser|versez|verse|versement|payer|payez|paye|paiement|"
            + "virer|virez|vire|virement|transferer|transferez|regler|reglez|reglement|"
            + "pay|paying|payment|transfer|wire|wiring)\\b|ادفع|تدفع|دفع|حول|تحويل)";

    private static final String MONEY_NOUN = "(?:\\b(?:avances?|cautions?|depot de garantie|reservation|"
            + "frais de dossier|deposit|advance|security deposit)\\b|دفعه مقدمه|مبلغ الحجز|ثمن الحجز|كفاله|وديعه)";

    /** Un verbe de paiement près d'un nom d'argent, dans un sens ou dans l'autre. */
    private static final Pattern DEPOSIT_PAIR = p(
            PAY_VERB + ".{0," + PROXIMITY + "}?" + MONEY_NOUN + "|" + MONEY_NOUN + ".{0," + PROXIMITY + "}?" + PAY_VERB
                    // « envoyer » seul est trop banal : il faut un nom d'argent sans ambiguïté
                    + "|\\b(?:envoyer|envoyez|envoie|send|sending)\\b.{0," + PROXIMITY
                    + "}?\\b(?:avance|caution|deposit|advance|acompte)\\b");

    /** Paiement annoncé pour plus tard (après la visite, à la remise des clés…) : ce n'est pas un acompte avant visite. */
    private static final Pattern DEPOSIT_LATER = p(
            "a la signature|lors de la signature|a la remise des cles|a l arrivee|sur place|apres la visite|"
                    + "apres avoir visite|upon arrival|on arrival|at signing|when you move in|"
                    + "after (the )?(visit|viewing)|عند الوصول|عند التوقيع|بعد الزياره|بعد المعاينه|عند استلام المفتاح");

    /** Paiement via l'application : c'est le parcours normal, pas un signal. */
    private static final Pattern DEPOSIT_ON_PLATFORM = p(
            "(sur|via|par|dans|depuis) (la |l |notre )?(plateforme|application|appli)\\b|"
                    + "(through|via|on|in) (the |our )?(platform|app|application)\\b|عبر (المنصه|التطبيق)");

    // ---------- PAYMENT_OFF_PLATFORM ----------

    private static final Pattern OFF_PLATFORM = p(
            "western union|moneygram|money gram|wafacash|cash plus|cashplus|\\bpaypal\\b|\\brib\\b|"
                    + "\\bmandat (cash|postal|poste|international)|\\b(par|via) mandat\\b|\\bcash\\b|\\bespeces\\b|"
                    + "en liquide|hors (de la |de l )?(plateforme|application|appli|app)\\b|"
                    + "en dehors (de la |de l )?(plateforme|application|appli)\\b|"
                    + "outside (of )?(the )?(platform|app|application)|off (the )?platform|"
                    + "حواله|خارج المنصه|خارج التطبيق|نقدا|كاش");

    // ---------- PRESSURE ----------

    /** Expressions banales qui contiennent un mot d'urgence : retirées avant l'analyse. */
    private static final Pattern PRESSURE_BENIGN = p("en cas d urgence|in case of emergency|في حاله الطوارئ");

    private static final Pattern PRESSURE = p(
            "\\burgent(e|es|s)?\\b|\\burgence\\b|derniere chance|dernier appel|dernieres? places?|"
                    + "plusieurs (personnes|etudiants|candidats|gens|locataires) (sont |se sont )?"
                    + "(interesse|veulent|me contactent|ont contacte|ont appele)\\w*|"
                    + "\\bavant (ce soir|demain|minuit|la fin de (la )?journee)|d ici (ce soir|demain)|"
                    + "\\b(decidez|reservez|confirmez|payez|virez|versez|repondez)\\b.{0,15}"
                    + "\\b(vite|rapidement|maintenant|aujourd hui|tout de suite|immediatement)\\b|"
                    + "\\burgently\\b|last chance|final call|\\bhurry\\b|act (fast|now)|"
                    + "(several|many|other|multiple) (people|students|candidates|tenants) (are |have )?"
                    + "(interested|asked|contacted|calling|waiting)|before (tonight|tomorrow|midnight)|"
                    + "\\b(decide|book|pay|confirm)\\b.{0,15}\\b(today|now|immediately|asap|quickly|right away)\\b|"
                    + "عاجل|مستعجل|اخر فرصه|فرصه اخيره|اليوم فقط|قبل الليل|قبل المساء|قبل غد|"
                    + "عده اشخاص|عدة اشخاص|اشخاص اخرون مهتمون|كثير من الناس مهتمين");

    // ---------- PRICE_CHANGE ----------

    /** Le message parle bien d'un loyer ou d'un prix mensuel (sinon un montant peut être n'importe quoi). */
    private static final Pattern RENT_WORDS = p(
            "\\b(loyer|prix|tarif|mensuel\\w*|par mois|mois|rent|price|monthly|month|per month)\\b|"
                    + "الايجار|الكراء|السعر|شهري|شهر");

    private static final Pattern AMOUNT = p(
            "(?<![\\d.,])(\\d{1,3}(?:[ .,]\\d{3})+(?:[.,]\\d{1,2})?|\\d+(?:[.,]\\d{1,2})?)\\s*"
                    + "(dh|dhs|mad|dirhams?|درهم|دراهم)");

    private MessageRiskAnalyzer() {
    }

    /** Signaux du message, sans doublon, dans l'ordre de l'énumération. */
    public static List<MessageFlag> analyze(String content, ListingContext ctx) {
        String text = normalize(content);
        if (text.isEmpty()) {
            return List.of();
        }
        EnumSet<MessageFlag> flags = EnumSet.noneOf(MessageFlag.class);
        // Une demande d'argent, une pression ou un loyer modifié sont des signaux sur ce que dit le PROPRIÉTAIRE de
        // l'annonce ; un locataire qui dit « c'est urgent » ou propose un acompte ne doit pas être signalé.
        boolean fromOwner = ctx != null && ctx.senderIsOwner();
        if (fromOwner && depositBeforeVisit(text, ctx)) {
            flags.add(MessageFlag.DEPOSIT_BEFORE_VISIT);
        }
        if (find(OFF_PLATFORM, text)) {
            flags.add(MessageFlag.PAYMENT_OFF_PLATFORM);
        }
        if (fromOwner && find(PRESSURE, PRESSURE_BENIGN.matcher(text).replaceAll(" "))) {
            flags.add(MessageFlag.PRESSURE);
        }
        if (fromOwner && priceChange(text, ctx)) {
            flags.add(MessageFlag.PRICE_CHANGE);
        }
        return List.copyOf(new ArrayList<>(flags));
    }

    private static boolean depositBeforeVisit(String text, ListingContext ctx) {
        if (ctx != null && ctx.tenantHasAcceptedBooking()) {
            return false;
        }
        if (DEPOSIT_LATER.matcher(text).find() || DEPOSIT_ON_PLATFORM.matcher(text).find()) {
            return false;
        }
        return find(DEPOSIT_STRONG, text) || find(DEPOSIT_PAIR, text);
    }

    private static boolean priceChange(String text, ListingContext ctx) {
        if (ctx == null || ctx.monthlyPrice() == null
                || ctx.monthlyPrice().signum() <= 0 || !RENT_WORDS.matcher(text).find()) {
            return false;
        }
        BigDecimal price = ctx.monthlyPrice();
        BigDecimal low = price.multiply(MIN_RENT_RATIO);
        BigDecimal high = price.multiply(MAX_RENT_RATIO);
        Matcher m = AMOUNT.matcher(text);
        while (m.find()) {
            BigDecimal amount = parseAmount(m.group(1));
            if (amount == null) {
                continue;
            }
            // En dessous de la moitié ou à partir du double du loyer : charges, caution, autre chose qu'un loyer.
            boolean plausibleRent = amount.compareTo(low) >= 0 && amount.compareTo(high) < 0;
            BigDecimal gap = amount.subtract(price).abs().divide(price, 4, RoundingMode.HALF_UP);
            if (plausibleRent && gap.compareTo(PRICE_TOLERANCE) > 0) {
                return true;
            }
        }
        return false;
    }

    /** Vrai si le motif apparaît au moins une fois sans négation devant, dans la même phrase. */
    private static boolean find(Pattern pattern, String text) {
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            if (!negatedBefore(text, m.start())) {
                return true;
            }
        }
        return false;
    }

    private static boolean negatedBefore(String text, int start) {
        int from = Math.max(0, start - NEGATION_WINDOW);
        // Ne pas commencer au milieu d'un mot : « casino » ne doit pas produire « no »
        if (from > 0 && text.charAt(from - 1) != ' ') {
            int space = text.indexOf(' ', from);
            from = space < 0 || space >= start ? start : space + 1;
        }
        String window = text.substring(from, start);
        // Une négation d'une phrase précédente ne compte pas
        int cut = Math.max(Math.max(window.lastIndexOf('.'), window.lastIndexOf('!')),
                Math.max(window.lastIndexOf('?'), Math.max(window.lastIndexOf('؟'), window.lastIndexOf('\n'))));
        return NEGATION.matcher(window.substring(cut + 1)).find();
    }

    /** « 1 800 », « 1.800 », « 1,800 », « 1800,50 » → nombre. null si illisible. */
    static BigDecimal parseAmount(String raw) {
        String s = raw.replace(" ", "");
        int dot = s.lastIndexOf('.');
        int comma = s.lastIndexOf(',');
        try {
            if (dot >= 0 && comma >= 0) {
                // Les deux présents : le dernier est la virgule décimale, l'autre sépare les milliers
                char decimal = dot > comma ? '.' : ',';
                char thousands = dot > comma ? ',' : '.';
                s = s.replace(String.valueOf(thousands), "").replace(decimal, '.');
            } else if (dot >= 0 || comma >= 0) {
                char sep = dot >= 0 ? '.' : ',';
                int count = s.length() - s.replace(String.valueOf(sep), "").length();
                boolean thousands = count > 1 || s.length() - s.lastIndexOf(sep) - 1 == 3;
                s = thousands ? s.replace(String.valueOf(sep), "") : s.replace(sep, '.');
            }
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Minuscules, sans accents ni voyelles brèves arabes, alef et ya unifiés, chiffres arabes en chiffres latins,
     * apostrophes en espaces. Appliquée au message ET aux motifs : les deux parlent la même langue normalisée.
     */
    static String normalize(String input) {
        if (input == null) {
            return "";
        }
        String t = Normalizer.normalize(input, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "");
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = Character.toLowerCase(t.charAt(i));
            if (c == '\u0649') {
                c = '\u064a';
            } else if (c == '\u0629') {
                c = '\u0647';
            } else if (c == '\u0640') {
                continue;
            } else if (c >= '\u0660' && c <= '\u0669') {
                c = (char) ('0' + (c - '\u0660'));
            } else if (c >= '\u06f0' && c <= '\u06f9') {
                c = (char) ('0' + (c - '\u06f0'));
            } else if (c == '\'' || c == '\u2019' || c == '\u2018' || c == '`' || c == '\u00b4'
                    || c == '\u00a0' || c == '\u202f') {
                c = ' ';
            }
            sb.append(c);
        }
        return sb.toString().replaceAll("[ \\t\\x0B\\f\\r]+", " ").trim();
    }

    private static Pattern p(String regex) {
        return Pattern.compile(normalize(regex));
    }
}
