# DECISIONS

## 2026-11-11 · Session 1 (J1)
- Équipe de 3, lots A (annonces, justificatif) / B (recherche, classement) / C (réservation, messagerie, Copilot). Lot B : Fza.
- Calendrier : J1 = 11/11/2026, J30 = 10/12/2026.
- Périmètre : app Android + backend Spring Boot + service Python (hypothèse retenue, non contredite).
- Stack : stack par défaut du brief ; Plus Jakarta Sans embarquée dans res/font.
- Modèle de données : la v2 (doc 02) remplace la v1.
- Référence de réservation : `SH-2026-0128` (écran, base de données, docs 02 et 04 à corriger).

### Incohérences du doc 04 (section 7), validées
1. Types : 4 valeurs (ROOM, STUDIO, APARTMENT, SHARED_ROOM) ; « Colocation » = libellé de SHARED_ROOM.
2. Équipements : catalogue unique de 6 codes ; « Meublé » reste un booléen.
3. Publication : Informations, Prix, Détails, Localisation, Photos, Récapitulatif.
4. Budget min : filtres seulement ; `budget_min` nullable dans le profil.
5. Mes réservations : s'ouvre depuis Profil.
6. Consentement Copilot : rien n'est enregistré avant « Autoriser » ; présélection = comme la maquette (coché).
7. Frais de service : `service_fee` conservé, fixé à 0.

### Autres décisions
- Annonce publiée : reste « Publiée » pendant le re-contrôle des champs sensibles ; « Suspendue » si le risque devient élevé.
- Design system : couleurs relevées sur la planche (rouge `#B93838` confirmé) ; neutres et badges échantillonnés sur l'image.

### 2026-11-19 · S1-15 (Fza) : cibles du graphe de navigation, vérifiées sur les 104 maquettes
Décisions prises par Fza (Lot B) d'après les usages courants des applications de réservation et les contraintes du projet. À relire par Asmae et Zineb dans la PR.
8. Types : « Appartement » ajouté dans Profil 2 et Filtres ; libellé « Colocation » aussi côté propriétaire (application de la décision n°1). Maquettes à corriger.
9. Équipements : les 6 codes et les libellés de `amenity.label_fr` sur tous les écrans, donc « Eau chaude » et « Bureau » ajoutés où ils manquent, « Machine à laver » partout (application de la décision n°2).
10. Rôle « Propriétaire » à l'inscription : active l'espace OWNER (`POST /me/spaces`), saute le profil locataire et arrive sur « Mes annonces ». Le profil locataire est demandé à la première bascule vers l'espace locataire.
11. Profil locataire 1 à 3 : à la première configuration, barre d'onglets masquée, flèche de retour et pas de « Passer » ; depuis Profil > Mes préférences, mêmes écrans avec barre visible et « Enregistrer ».
12. « Passer » (Découverte) mène à Inscription. Suppression de compte : retour à Découverte 1, session effacée. Déconnexion : retour à Connexion.
13. Pas de mode invité en v1 : « Explorer sans compte » est retiré de l'écran Session expirée (les routes de recherche exigent un JWT et le classement dépend du profil locataire).
14. Consentement Copilot : proposé uniquement au moment de l'usage, depuis le Conseil privé de la messagerie ; gestion ensuite dans Réglages (complète la décision n°6).
15. « Proposer d'autres dates » (propriétaire) : pas de contre-offre en v1 ; le bouton ouvre la conversation avec un message prérempli (aucun nouveau statut de réservation).
16. Alternatives proches : affichées quand la recherche stricte est vide mais qu'un assouplissement limité du budget donne des résultats ; sinon « Aucun résultat ». Le budget du profil ne change jamais sans accord (S3-B1).
17. Notifications : 5 clés `messages`, `booking_updates`, `listing_updates`, `copilot_tips`, `news` ; `copilot_tips` et `news` désactivées par défaut (maquette), les trois autres activées. L'API fournit ces valeurs quand aucune ligne n'existe ; la table garde `DEFAULT true`.
18. Écrans à créer, sans maquette : Mot de passe oublié (p2 : saisie de l'e-mail puis confirmation neutre), Galerie photos (p3), Apparence (p3, avec S4-02).
19. Consentement Copilot présélectionné comme la maquette (« Analyse de la conversation » activée) : la décision n°6 est confirmée. Rien n'est enregistré avant « Autoriser ». La revalidation au regard de la loi 09-08 reste en S2-D2.
20. Réglages · Consentements Copilot garde ses 3 lignes (Préférences de recherche, Annonces et favoris, Conversation sélectionnée). Le contrat actuel n'a que 2 portées (`CONVERSATION_ANALYSIS`, `AUTO_SUGGESTIONS`) et la contrainte CHECK de `copilot_consent` (V2, non modifiable) les limite à ces 2 valeurs : la 3e portée et le rattachement des 3 lignes aux portées se font en S3-C1, avec une nouvelle migration (V4) et la mise à jour de `ConsentScope`. Pas de changement de contrat en S1.

### 2026-12-02 · S2-C1 (Zineb) : réservations côté locataire
21. Total estimé = `monthly_price × jours / 30`, jours = `end_date − start_date`, arrondi à 2 décimales (HALF_UP), en MAD. `service_fee` reste à 0 (décision 7).
22. Conflit de dates : à la demande, vérification contre les réservations `ACCEPTED` uniquement (mêmes bornes incluses que la contrainte d'exclusion). Plusieurs demandes `REQUESTED` peuvent se chevaucher ; le chevauchement est tranché à l'acceptation (S2-C2).
23. Nouveau code d'erreur `BOOKING_INVALID_STATE` (409) : transition interdite (ex. annuler une réservation déjà annulée) ou séjour déjà commencé.
24. `GET /me/bookings` : `active` = REQUESTED + ACCEPTED ; `history` = REFUSED + CANCELLED + COMPLETED.
25. Une réservation n'est visible que par son locataire et le propriétaire de l'annonce ; tout autre utilisateur reçoit 404. On ne peut pas réserver sa propre annonce (403) ni une annonce non publiée (404).


### 2026-12-02 · S2-C2 (Zineb) : demandes côté propriétaire et job « Terminée »
26. `GET /me/booking-requests` : toutes les demandes reçues sur mes annonces, tous statuts confondus, les `REQUESTED` d'abord puis les plus récentes.
27. Accepter et refuser : réservé au propriétaire de l'annonce (tout autre utilisateur, locataire compris, reçoit 404) et uniquement depuis `REQUESTED`, sinon 409 `BOOKING_INVALID_STATE`.
28. Accepter : vérification du chevauchement avec les `ACCEPTED` puis mise à jour dans une seule transaction, ligne verrouillée. Si la contrainte d'exclusion refuse malgré tout (acceptation simultanée), la réponse est la même : 409 `BOOKING_DATES_CONFLICT`. Les autres demandes `REQUESTED` qui chevauchent ne sont pas refusées automatiquement.
29. Job « Terminée » : chaque jour à 00:10 UTC, les `ACCEPTED` dont `end_date` est atteinte passent à `COMPLETED` (la comparaison `<=` rattrape les jours manqués). Les demandes jamais traitées restent `REQUESTED`, car la machine d'états interdit `REQUESTED` → `COMPLETED`.

### 2026-12-11 · S2-A1 (Asmae) : annonces côté propriétaire
30. Nouveaux codes d'erreur (409) : `INVALID_STATE` (modification, suppression ou transition d'annonce interdite) et `LISTING_HAS_UPCOMING_BOOKING` (suppression refusée : réservation `ACCEPTED` dont `end_date` n'est pas passée).
31. Annonce d'un autre propriétaire : 403 `FORBIDDEN` (demandé par l'issue), contrairement aux réservations (404). Identifiant inconnu : 404.
32. `PATCH /me/listings/{id}` : permis en DRAFT, PUBLISHED, ON_HOLD, SUSPENDED ; refusé en UNDER_REVIEW (409). Il ne change jamais le statut (le corps n'a pas de champ `status`) : une annonce PUBLISHED reste PUBLISHED. Les transitions passent par `OwnerListingService.changeStatus` (soumission S2-A2, publication S3-A2, suspension S3-A3).
33. Suppression : DRAFT ou PUBLISHED seulement (docs/06). Une annonce ayant un historique de réservations ne peut pas être supprimée (409 `INVALID_STATE`) : `booking.listing_id` n'a pas de cascade et V2 n'a pas de suppression logique. À valider : sinon, migration V10 `deleted_at`.
34. PATCH partiel : un champ absent ou null reste inchangé (on ne peut pas vider un champ) ; `amenities`, si présent, remplace toute la liste.

### 2026-12-12 · S2-A2 (Asmae) : photos et soumission
35. Photos : JPEG ou PNG seulement, 5 Mo maximum, 10 photos par annonce. Le type est reconnu par les premiers octets du fichier et par un décodage réel de l'image (jamais par le nom ni le Content-Type envoyés) ; le fichier est stocké sous un nom aléatoire généré par le serveur. Un fichier exécutable est donc refusé (400 VALIDATION_ERROR).
36. La première photo est la couverture (position 0). Elle est unique, garantie par un index unique partiel (migration V10). Ajout : en fin de liste ; suppression de la couverture : la suivante prend le relais ; ordre : `PUT .../photos/order` doit contenir exactement les photos de l'annonce.
37. Les photos sont stockées sur un volume Docker (`SHS_MEDIA_DIR`) et servies par `GET /media/listings/{id}/{fichier}`, route publique (noms aléatoires non devinables, comme une URL de CDN). `listing_photo.url` contient le chemin relatif `/media/...`. À valider : sinon, route authentifiée et intercepteur Coil côté Android (S2-A4).
38. Modification de photos : permise comme PATCH (sauf UNDER_REVIEW, 409 INVALID_STATE). Une annonce PUBLISHED ne peut pas supprimer sa dernière photo (409).
39. `phash` = dHash 64 bits (grille 9x8 en niveaux de gris, comparaison horizontale), 16 caractères hexadécimaux, calculé à l'ajout, pour la détection de doublons de S3-A3.
40. `POST /me/listings/{id}/submit` : depuis DRAFT, ON_HOLD ou SUSPENDED vers UNDER_REVIEW ; sinon 409 INVALID_STATE. Champs requis : title, description, type, priceMonthly, availableFrom, addressText, city, position (latitude/longitude) et au moins 1 photo ; sinon 422 VALIDATION_ERROR avec `details` par champ. `PROOF_REQUIRED` n'est pas contrôlé ici (le justificatif est déposé après la soumission, docs/11) : S3-A2. Liste des champs requis à comparer au Récapitulatif de la maquette.

### 2026-12-12 · S2-A3 (Asmae) : publication côté Android
41. Le brouillon vit côté API : `POST /me/listings` à « Continuer · Prix », puis `PATCH` à chaque étape avec `draftStep` = étape suivante. Les photos s'envoient une par une dès le choix (`POST .../photos`), la couverture est la première ; le glisser-déposer envoie `PUT .../photos/order` au relâchement. « Soumettre pour vérification » appelle `POST /me/listings/{id}/submit`. Position : centre de la carte OpenStreetMap, par défaut Al Hoceïma.

### 2026-12-12 · S2-A4 : Mes annonces et changement d'espace (Android)
42. « Mes annonces » lit `GET /me/listings` ; l'ordre est celui de l'API. Les filtres (Toutes, Publiée, Brouillon, En vérification, En attente, Suspendue) sont appliqués côté application. Après la soumission, le propriétaire revient sur Mes annonces (l'écran « Preuve d'autorisation » est du lot S3).
43. Bascule d'espace : `PUT /me/active-space`, précédée de `POST /me/spaces` si l'espace OWNER n'existe pas encore ; un 403 vers TENANT mène à Profil locataire 1 (décision 10). L'activité reconstruit la pile à la racine du graphe pour ne pas garder l'autre espace.
44. Écart maquette : la carte affiche « Risque moyen · 42/100 » mais `ListingCard` n'a pas de `riskScore` ; l'app n'affiche que le niveau. À trancher (ajouter `riskScore` au contrat en S3-A3 ?).

### 2026-12-14 · S2-D1 (Asmae) : conservation des justificatifs et seuil de suspension
45. Conservation : `owner_proof.retention_until` = date du dépôt + **12 mois**. Un nouveau dépôt repart pour 12 mois. Si l'annonce est supprimée ou si le compte est supprimé, `retention_until` est ramené à la date de suppression + **30 jours** (même délai que la purge de compte, S4-05). La tâche de purge (S4-05, étape 2) supprime le fichier chiffré et la ligne quand `retention_until` est dépassée. Raison : le justificatif ne sert qu'à contrôler la cohérence du nom et de l'adresse et à traiter un litige ; une fois l'annonce retirée, il n'a plus de finalité. Le `file_hash` seul n'est pas un contenu et sert à la détection de doublons (S3-A3).
46. Suspension automatique, deux règles indépendantes : (a) **3 signalements distincts** (un par utilisateur, `report` UNIQUE, hors propriétaire) font passer l'annonce `PUBLISHED → SUSPENDED`, dans la même transaction (S3-B2, étape 5), quel que soit le motif ; (b) un niveau de risque **HIGH** (score ≥ 65, S3-A3) donne `ON_HOLD` au dépôt du justificatif (S3-A2, étape 4) et `SUSPENDED` si l'annonce est déjà `PUBLISHED` (cohérent avec « Suspendue si le risque devient élevé », S1). Raison : 1 ou 2 signalements restent possibles par malveillance ; 3 personnes distinctes forment un signal sérieux. Ce sont des signaux d'attention, jamais une accusation ; le propriétaire peut corriger et resoumettre (`SUSPENDED → UNDER_REVIEW`, décision 40).
47. Loi 09-08 (CNDP), **risque noté, pas un avis juridique** : finalité unique (vérification de cohérence), durée limitée et justifiée (décision 45), chiffrement AES-GCM, `file_ref` jamais exposé, aucun contenu en clair dans les logs. Reste à vérifier par l'équipe : la déclaration ou l'autorisation du traitement auprès de la CNDP et l'information de l'utilisateur au moment du dépôt. Valeurs reportées dans S3-A2 (`retention_until`), S3-B2 (seuil de 3) et S4-05 (purge). À valider : Fatima et Zineb dans la PR.

### 2026-12-14 · S2-D3 (Asmae) : badges en mode sombre et ombre
48. Badges sombres relevés à la pipette sur les 5 écrans sombres : fond `#1A2D34` (surface) pour ok/warn/danger/neutral, texte `#83DDCB` (ok), `#FFA6A6` (warn, danger), `#ADBDC4` (neutral). `done` non relevé (aucun écran sombre), valeurs estimées conservées. Ombre « 0/6/20 » : en sombre elle est quasi invisible (écart ≤ 2/255), la séparation vient de la bordure `#35515B` ; `elevation_card` reste à 6 dp.

### 2026-12-15 · S3-A2 (Asmae) : dépôt du justificatif et publication
N. Une annonce n'est publiée (UNDER_REVIEW vers PUBLISHED) que si son dernier justificatif est VERIFIED et que le risque est LOW ou MEDIUM ; justificatif à compléter, incohérent ou risque HIGH donne ON_HOLD (docs/06). Garde-fou : OwnerListingService.changeStatus refuse toute publication sans justificatif VERIFIED (422 PROOF_REQUIRED).
N+1. Un nouveau dépôt REMPLACE le précédent (ligne et fichier chiffré supprimés, conservation repartie à 12 mois, décision 45) : ON_HOLD et SUSPENDED repassent en UNDER_REVIEW ; une annonce PUBLISHED reste en ligne jusqu'au résultat, puis passe SUSPENDED si le document est INCONSISTENT ou le risque HIGH (décision 46) ; « à compléter » la laisse en ligne.
N+2. Vérification asynchrone : si le service intelligence est indisponible, le justificatif reste PENDING (3 essais, puis reprise planifiée chaque minute pendant 24 h) ; jamais de publication sans résultat. Fichiers JPEG, PNG ou WEBP de 10 Mo maximum, chiffrés en AES-256-GCM avec SHS_PROOF_KEY (obligatoire), sur un volume distinct de /media. Le résultat de risque est écrit dans trust_score (le calcul réel arrive avec S3-A3).

### 2026-12-17 · S3-B1 : classement multicritère et assouplissement des filtres
N+3. Le score vient du service intelligence (`POST /internal/rank`) : 4 critères (budget, distance, équipements, note) pondérés par les importances du profil (0 à 100, défauts 90/75/70/40 sans profil). Un critère sans donnée est ignoré et les poids sont renormalisés. Le calcul est testé en pytest (`intelligence/tests/test_ranking.py`).
N+4. Le risque est appliqué par le backend (`MatchRules`) : HIGH exclu de la recherche (0 sur `/match`), MEDIUM multiplie le score par 0,9. Le facteur s'applique au pourcentage AFFICHÉ, pour que l'ordre de la liste corresponde aux nombres vus par l'utilisateur.
N+5. Assouplissement si la recherche ne renvoie rien : budget maximum +10 % (`relaxed = BUDGET`), puis, s'il reste vide et qu'une distance est demandée, distance +50 % avec le budget déjà assoupli (`relaxed = DISTANCE`). Un seul niveau, jamais au-delà ; le score est toujours calculé avec les critères ORIGINAUX, donc une annonce hors budget est pénalisée.
N+6. Service intelligence indisponible : la recherche, le détail et les favoris ne tombent pas en panne, ils affichent le score provisoire de 80 % et l'ordre par date de publication ; `GET /listings/{id}/match` répond 503 (il n'a pas d'autre valeur à donner). Seul le nom de l'exception est journalisé, jamais de donnée de profil.
N+7. Tri COMPATIBILITY : classement des 500 annonces publiées les plus récentes de la zone, tri stable (score décroissant puis plus récente), pagination ensuite. Les tris PRICE et DISTANCE gardent l'ordre SQL et ne font que noter la page affichée.
N+8. Les points forts et points de vigilance (3 maximum chacun) sont rédigés en français par le service intelligence ; leur traduction (EN, AR) reste à faire.

### Décision
**Google Gemini via AI Studio** pour le développement, modèle `gemini-3.5-flash-lite`
avec `gemini-flash-lite-latest` en secours. Test validé le 2026-11-30 (HTTP 200).
Les modèles récents (3.x flash, 4) renvoient parfois 503 (forte demande) et
`gemini-2.5-flash` est retiré pour les nouveaux comptes : le `llm_client` doit
gérer retry et bascule. Plan B : Groq ou Mistral.
### 2026-12-17 · S3-B2 : avis vérifiés et signalements
R1. Un avis n'est accepté que sur une réservation COMPLETED du locataire connecté, une seule fois par réservation (contrainte UNIQUE, réservation verrouillée pendant l'écriture). Sinon 422 `INVALID_STATE` (statut ou avis déjà publié) ; réservation d'un autre locataire ou inconnue : 404, pour ne pas révéler son existence.
R2. `rating_avg` et `review_count` de l'annonce sont recalculés depuis la table `review` à chaque avis (jamais d'incrément) : moyenne arrondie à 2 décimales, 0 sans avis.
R3. L'auteur d'un avis n'apparaît que sous la forme « Prénom N. » (prénom + initiale du dernier mot du nom) : ni nom complet, ni e-mail, ni identifiant (loi 09-08, minimisation).
R4. `GET /listings/{id}/reviews` : annonces PUBLISHED seulement (404 sinon), du plus récent au plus ancien, 20 par page par défaut, 50 au maximum.
R5. Signalement : annonces PUBLISHED seulement (404 sinon), refusé sur sa propre annonce (403), un par utilisateur et par annonce ; le deuxième reçoit 409 `ALREADY_REPORTED` (code ajouté au contrat). Aucun effet automatique sur l'annonce : la modération (seuil de suspension, décision 46) reste à brancher.
R6. Le contrat prévoit 422 pour l'avis ; on garde 422 `INVALID_STATE` ici, alors que les autres routes utilisent 409 pour le même code : à harmoniser plus tard si l'équipe le souhaite.

### 2026-12-17 · S3-B3 : carte, alternatives proches, points forts
C1. `ListingCard` porte `latitude` et `longitude`, ARRONDIES à 3 décimales (environ 100 m) : la carte place l'annonce dans son quartier sans publier l'adresse exacte (« Votre adresse exacte n'est pas publiée »). Nulles si l'annonce n'a pas de position.
C2. La carte charge `GET /listings/search?bbox=…` 400 ms après la fin du déplacement (un seul appel par geste, l'appel précédent est annulé), 50 annonces au maximum, avec les critères actifs sauf la distance (l'emprise la remplace). Si le serveur a assoupli un critère pour cette emprise, la carte n'affiche rien plutôt que des logements hors budget.
C3. Tuiles OpenStreetMap (Mapnik) avec l'attribution « © OpenStreetMap contributors » dessinée par osmdroid (CopyrightOverlay), nom d'application envoyé aux serveurs de tuiles.
C4. La position de l'utilisateur n'est jamais demandée au démarrage : seulement quand il touche « Ma position », après l'écran d'explication « Autorisation · Localisation ». Le suivi est coupé dès que l'écran quitte le premier plan ; un refus laisse la carte utilisable.
C5. Alternatives proches : quand `relaxed` vaut BUDGET ou DISTANCE, l'écran s'ouvre à la place de Résultats, avec un bandeau, les nouvelles limites (+10 % de budget, +50 % de rayon) et un bouton « Modifier ». Les critères de l'utilisateur ne sont jamais modifiés à sa place. Explorer ne recommande pas ces annonces.
C6. Détail : les points forts et de vigilance viennent de `GET /listings/{id}/match` (3 au maximum chacun, en français pour l'instant, décision N+8) ; si le service de classement est arrêté, ils sont simplement absents.

### 2026-12-17 · S3-C3 : signaux d'alerte de messagerie
M1. Les signaux (`message.risk_flags`) sont calculés à l'envoi (`POST /conversations/{id}/messages`) par `MessageRiskAnalyzer` : règles explicites (mots-clés et motifs en français, arabe, anglais), classe pure sans base, sans réseau, sans LLM. Le contenu du message n'est jamais journalisé.
M2. Un signal est une alerte, pas une conclusion : en cas de doute, pas de signal. Une expression niée dans la même phrase (« pas d'acompte », « jamais en cash », « لا تدفع عربون ») ne déclenche rien ; un paiement annoncé pour plus tard (signature, remise des clés, après la visite) ou via l'application n'est pas un acompte avant visite.
M3. `DEPOSIT_BEFORE_VISIT` : demande d'argent (acompte, avance, caution, réservation, virement, deposit, عربون…) tant que le locataire n'a aucune réservation ACCEPTED ou COMPLETED sur CETTE annonce. `PAYMENT_OFF_PLATFORM` : Western Union, mandat, espèces, cash, RIB, PayPal, « hors plateforme », حوالة…. `PRESSURE` : urgence (urgent, dernière chance, avant ce soir, « plusieurs personnes intéressées »…). `PRICE_CHANGE` : un montant en MAD/DH/درهم écarté de plus de 5 % du loyer de l'annonce, à condition que le message parle de loyer ou de prix mensuel et que le montant soit plausible comme loyer (entre la moitié et le double du loyer : une caution ou des charges ne comptent pas).
M4. Choix de prudence : `DEPOSIT_BEFORE_VISIT`, `PRESSURE` et `PRICE_CHANGE` ne sont évalués que sur les messages du PROPRIÉTAIRE de l'annonce ; un locataire qui écrit « c'est urgent » ou propose un acompte ne doit pas être signalé à tort. `PAYMENT_OFF_PLATFORM` vaut pour les deux côtés. À revoir si l'équipe veut un autre périmètre.
M5. Les listes de mots sont un point de départ à compléter par l'équipe : un mot ajouté = une ligne dans `MessageRiskAnalyzer` et ses exemples dans `MessageRiskAnalyzerTest`. Les anciens messages ne sont pas recalculés. L'alerte côté application (messages de l'AUTRE personne, textes neutres) reste à faire côté Android.

## Points ouverts
- Fournisseur du LLM externe (non précisé).
- Couleurs de badges en mode sombre (à relever sur les 5 écrans sombres).
- Ombre « 0/6/20 » approximée par une élévation de 6 dp (à comparer).
- Consentement Copilot : coché par défaut (maquette, décisions 6 et 19) à revalider au regard de la loi 09-08 (CNDP), S2-D2.
- Quota Copilot (S2-D2).
- Conformité loi 09-08 (CNDP) à vérifier.
- Consentements : 3 lignes à l'écran (décision 20) contre 2 portées dans l'API ; migration V4 et `ConsentScope` à faire en S3-C1.
- Navigation : entrée dans l'espace propriétaire à l'ouverture de l'app (dernier espace actif ?), sous-écrans de « Modifier l'annonce », permission caméra pour la photo de profil.
