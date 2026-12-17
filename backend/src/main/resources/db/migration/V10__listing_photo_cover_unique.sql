-- S2-A2 : une seule photo de couverture par annonce, garantie par la base.
-- Nettoie d'abord d'éventuels doublons : seule la première couverture (par position) est gardée.
WITH ranked AS (
  SELECT id, row_number() OVER (PARTITION BY listing_id ORDER BY position, id) AS rn
  FROM listing_photo WHERE is_cover
)
UPDATE listing_photo p SET is_cover = false FROM ranked r WHERE p.id = r.id AND r.rn > 1;

CREATE UNIQUE INDEX uq_listing_photo_cover ON listing_photo (listing_id) WHERE is_cover;
