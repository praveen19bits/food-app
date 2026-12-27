-- Replaces all data in the LNP database. Run by "lnp.py seed", which sets the :variables
-- from [data] in phase.toml.
\set ON_ERROR_STOP on
CREATE EXTENSION IF NOT EXISTS pgcrypto;

BEGIN;
TRUNCATE app_user, lunch_group, membership, restaurant, menu_item, opening_hours, lunch_round,
         round_option, vote, notification, payment, photo RESTART IDENTITY;

-- One hash for everybody: BCrypt is slow on purpose, and all users have the same password.
-- Logging in costs the app as much as for real users.
INSERT INTO app_user (id, created_at, updated_at, email, name, password_hash)
SELECT u, now(), now(), 'user' || u || '@lnp.test', 'User ' || u, h.hash
FROM generate_series(1, :users) u,
     (SELECT crypt(:'password', gen_salt('bf', :bcrypt_cost)) AS hash) h;

-- User 1 owns group 1, user 2 owns group 2, and so on
INSERT INTO lunch_group (id, created_at, updated_at, name, time_zone, owner_id)
SELECT g, now(), now(), 'Group ' || g, 'UTC', g FROM generate_series(1, :groups) g;

-- Deals the users out over the groups, like cards
INSERT INTO membership (group_id, user_id, created_at, updated_at)
SELECT (u - 1) % :groups + 1, u, now(), now() FROM generate_series(1, :users) u;

INSERT INTO restaurant (id, created_at, updated_at, cuisine, name, rating, group_id)
SELECT (g - 1) * :restaurants_per_group + n, now(), now(), 'Cuisine ' || n, 'Restaurant ' || n,
       (n % 5) + 0.5, g
FROM generate_series(1, :groups) g, generate_series(1, :restaurants_per_group) n;

INSERT INTO menu_item (restaurant_id, name, position)
SELECT id, 'Dish ' || p, p FROM restaurant, generate_series(0, 4) p;

INSERT INTO opening_hours (restaurant_id, day_of_week, opens_at, closes_at)
SELECT id, d, '11:00', '22:00' FROM restaurant, generate_series(1, 7) d;

-- Round 0 is today's and open. It closes in a week, so that no test runs into the closing time.
INSERT INTO lunch_round (created_at, updated_at, round_date, closes_at, status, group_id)
SELECT now(), now(), (now() AT TIME ZONE 'UTC')::date, now() + interval '7 days', 'OPEN', g
FROM generate_series(1, :groups) g;

-- The older ones are closed, and marked as notified so that the app doesn't start doing it
INSERT INTO lunch_round (created_at, updated_at, round_date, closes_at, closed_at,
                         notifications_queued_at, status, group_id)
SELECT t, t, (t AT TIME ZONE 'UTC')::date, t, t, t, 'CLOSED', g
FROM generate_series(1, :past_rounds_per_group) d,
     LATERAL (SELECT now() - d * interval '1 day' AS t) past,
     generate_series(1, :groups) g;

INSERT INTO round_option (round_id, restaurant_id, created_at, updated_at, restaurant_name)
SELECT r.id, o.id, r.created_at, r.created_at, o.name
FROM lunch_round r JOIN restaurant o ON o.group_id = r.group_id;

-- Every member voted in every past round. Today's round starts without votes.
INSERT INTO vote (round_id, user_id, restaurant_id, created_at, updated_at)
SELECT r.id, m.user_id,
       (r.group_id - 1) * :restaurants_per_group + 1 + floor(random() * :restaurants_per_group)::bigint,
       r.created_at, r.created_at
FROM lunch_round r JOIN membership m ON m.group_id = r.group_id
WHERE r.status = 'CLOSED';

UPDATE lunch_round r SET winner_restaurant_id = w.restaurant_id
FROM (SELECT DISTINCT ON (round_id) round_id, restaurant_id
      FROM vote GROUP BY round_id, restaurant_id
      ORDER BY round_id, count(*) DESC) w
WHERE r.id = w.round_id;

-- The IDs above were chosen here, so the counters have to catch up
SELECT setval(pg_get_serial_sequence('app_user', 'id'), :users),
       setval(pg_get_serial_sequence('lunch_group', 'id'), :groups),
       setval(pg_get_serial_sequence('restaurant', 'id'), :groups * :restaurants_per_group) \g /dev/null
COMMIT;

ANALYZE;
SELECT (SELECT count(*) FROM app_user) AS users, (SELECT count(*) FROM lunch_group) AS groups,
       (SELECT count(*) FROM restaurant) AS restaurants, (SELECT count(*) FROM lunch_round) AS rounds,
       (SELECT count(*) FROM vote) AS votes;
