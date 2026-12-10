-- Jeu de données de démonstration pour la recherche d'annonces (S2-B1) : 45 annonces autour d'Al Hoceima.
-- Données fictives (aucune personne réelle). Migration RÉPÉTABLE, chargée uniquement avec
-- SPRING_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/seed (docker-compose.yml, développement) :
-- jamais en production, et sans numéro de version, donc sans conflit avec les futures migrations V4, V5...
-- Idempotente : relancée, elle n'écrase rien (identifiants fixes + ON CONFLICT / NOT EXISTS).

INSERT INTO app_user (id, email, password_hash, full_name, active_space)
VALUES ('00000000-0000-4000-8000-0000000000d1', 'demo.proprietaire@example.invalid',
        '!compte-demo-sans-connexion', 'Propriétaire Démo', 'OWNER')
ON CONFLICT DO NOTHING;

INSERT INTO user_space (user_id, space)
VALUES ('00000000-0000-4000-8000-0000000000d1', 'OWNER')
ON CONFLICT DO NOTHING;

-- 45 annonces : types, prix (800 à 3 000 MAD), positions (≈ 4 km autour de l'ENSAH) variés.
-- Statut : 34 PUBLISHED, les 11 autres (DRAFT, UNDER_REVIEW, ON_HOLD, SUSPENDED) ne sont jamais renvoyées par la recherche.
INSERT INTO listing (id, owner_id, title, description, type, price_monthly, charges_included,
                     deposit_amount, address_text, city, location, surface_m2, bedrooms, furnished,
                     available_from, status, draft_step, rating_avg, review_count, published_at)
SELECT ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid,
       '00000000-0000-4000-8000-0000000000d1',
       'Annonce démo ' || n,
       'Logement fictif pour tester la recherche.',
       (ARRAY['ROOM', 'STUDIO', 'APARTMENT', 'SHARED_ROOM'])[1 + n % 4],
       800 + ((n * 137) % 2200 / 50) * 50,
       n % 2 = 0,
       800 + ((n * 137) % 2200 / 50) * 50,
       'Quartier démo ' || n,
       'Al Hoceima',
       ST_SetSRID(ST_MakePoint(-3.8617 + ((n * 37) % 60 - 30) / 700.0,
                               35.1725 + ((n * 53) % 60 - 30) / 700.0), 4326)::geography,
       12 + (n * 7) % 60,
       1 + n % 3,
       n % 3 <> 0,
       current_date + ((n % 5) * 15 - 15),
       CASE WHEN n % 9 = 0 THEN 'DRAFT'
            WHEN n % 11 = 0 THEN 'UNDER_REVIEW'
            WHEN n = 13 THEN 'ON_HOLD'
            WHEN n = 17 THEN 'SUSPENDED'
            ELSE 'PUBLISHED' END,
       CASE WHEN n % 9 = 0 THEN 3 ELSE 6 END,
       round((3 + (n % 20) / 10.0)::numeric, 2),
       n % 12,
       now() - (n || ' days')::interval
FROM generate_series(1, 45) AS n
ON CONFLICT (id) DO NOTHING;

-- Équipements : chaque annonce en a 2 à 5, selon un motif régulier.
INSERT INTO listing_amenity (listing_id, amenity_code)
SELECT ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid, a.code
FROM generate_series(1, 45) AS n
JOIN amenity a ON (n + a.sort_order) % 3 <> 0 OR a.code = 'WIFI'
ON CONFLICT DO NOTHING;

INSERT INTO listing_photo (listing_id, url, position, is_cover)
SELECT ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid,
       'https://example.invalid/demo/annonce-' || n || '.jpg', 0, true
FROM generate_series(1, 45) AS n
WHERE NOT EXISTS (SELECT 1 FROM listing_photo ph
                  WHERE ph.listing_id = ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid);

-- Justificatifs et indices de risque pour une partie des annonces.
INSERT INTO owner_proof (listing_id, owner_id, document_type, file_ref, file_hash, status, verified_at)
SELECT ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid,
       '00000000-0000-4000-8000-0000000000d1', 'TITLE_DEED',
       'demo-sans-fichier-' || n, 'demo-hash-' || n,
       CASE WHEN n % 4 = 0 THEN 'PENDING' ELSE 'VERIFIED' END,
       CASE WHEN n % 4 = 0 THEN NULL ELSE now() END
FROM generate_series(1, 45) AS n
WHERE n % 3 <> 2
  AND NOT EXISTS (SELECT 1 FROM owner_proof op
                  WHERE op.listing_id = ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid);

INSERT INTO trust_score (listing_id, risk_score, level)
SELECT ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid,
       (n * 11) % 60,
       CASE WHEN (n * 11) % 60 < 20 THEN 'LOW' WHEN (n * 11) % 60 < 40 THEN 'MEDIUM' ELSE 'HIGH' END
FROM generate_series(1, 45) AS n
WHERE n % 3 <> 2
  AND NOT EXISTS (SELECT 1 FROM trust_score ts
                  WHERE ts.listing_id = ('00000000-0000-4000-8001-' || lpad(n::text, 12, '0'))::uuid);
