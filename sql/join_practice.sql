-- CarMatch JOIN practice (Stage 2, item 9)
--
-- Twelve read-only queries on the catalogue schema, from a basic JOIN to window functions.
-- Each one has: the question, the concept it shows, the query, and its result on the seed data.
-- Run all of them from the project root (read-only, safe on your real database):
--   psql -U postgres -h localhost -d car_dealership -f sql/join_practice.sql
-- Or paste one query at a time into an interactive psql session.
--
-- "-- expect: N rows" lines are checked by JoinPracticeTest, so this file can't silently go stale.
--
-- Table aliases used throughout:  mk = makes, m = models, my = model_years, t = trims,
--                                 c = configurations, cs = car_specs, p = pricing
-- Since schema V2 a car is a configuration (one powertrain of one trim), so queries start from configurations.


-- Q1. List every car in the catalogue with its price, cheapest MSRP first.
-- Concept: INNER JOIN chain. Each JOIN follows one foreign key: configuration -> trim -> model year -> model
-- -> make, plus the two 1:1 tables (specs and pricing belong to the configuration).
-- An INNER JOIN keeps only rows that have a match on both sides.
-- This is the same join JdbcCarRepository runs to rebuild a Car.
-- expect: 44 rows
SELECT mk.name AS make, m.name AS model, my.year, t.trim_name AS trim, p.msrp, p.used_market_value
FROM configurations c
JOIN trims t        ON c.trim_id = t.id
JOIN model_years my ON t.model_year_id = my.id
JOIN models m       ON my.model_id = m.id
JOIN makes mk       ON m.make_id = mk.id
JOIN pricing p      ON p.configuration_id = c.id
ORDER BY p.msrp, make, model;


-- Q2. How many cars does each make have?
-- Concept: GROUP BY collapses many rows into one per group; COUNT(*) counts the rows in each group.
-- Every column in SELECT must be either grouped or inside an aggregate.
-- Result: Toyota 6, Ford 5, Honda 5, Chevrolet 3, Nissan 3, Subaru 3, ... 22 makes in total.
-- expect: 22 rows
SELECT mk.name AS make, COUNT(*) AS cars
FROM configurations c
JOIN trims t        ON c.trim_id = t.id
JOIN model_years my ON t.model_year_id = my.id
JOIN models m       ON my.model_id = m.id
JOIN makes mk       ON m.make_id = mk.id
GROUP BY mk.name
ORDER BY cars DESC, make;


-- Q3. Average used price per make, only for makes with at least 3 cars.
-- Concept: HAVING filters groups after aggregation (WHERE filters rows before it).
-- ROUND(..., 0) keeps the output readable; AVG of DECIMAL returns DECIMAL.
-- expect: 6 rows
SELECT mk.name AS make, COUNT(*) AS cars, ROUND(AVG(p.used_market_value), 0) AS avg_used_price
FROM configurations c
JOIN trims t        ON c.trim_id = t.id
JOIN model_years my ON t.model_year_id = my.id
JOIN models m       ON my.model_id = m.id
JOIN makes mk       ON m.make_id = mk.id
JOIN pricing p      ON p.configuration_id = c.id
GROUP BY mk.name
HAVING COUNT(*) >= 3
ORDER BY avg_used_price DESC;


-- Q4. Which makes have no cars in the catalogue?
-- Concept: LEFT JOIN keeps every row from the left table even without a match; the missing side is NULL.
-- "LEFT JOIN ... WHERE right.id IS NULL" is an anti-join: rows with NO match.
-- On the seed data every make has a car, so the answer is empty. Add a make without cars
-- (INSERT INTO makes (name) VALUES ('Lotus');) and it appears here; an INNER JOIN would never show it.
-- expect: 0 rows
SELECT mk.name AS make
FROM makes mk
LEFT JOIN models m ON m.make_id = mk.id
WHERE m.id IS NULL
ORDER BY mk.name;


-- Q5. The same question as Q4, written with NOT EXISTS.
-- Concept: a correlated subquery runs once per outer row (it refers to mk.id from outside).
-- NOT EXISTS and the LEFT JOIN anti-join give the same result; NOT EXISTS often reads more clearly.
-- expect: 0 rows
SELECT mk.name AS make
FROM makes mk
WHERE NOT EXISTS (SELECT 1 FROM models m WHERE m.make_id = mk.id)
ORDER BY mk.name;


-- Q6. Cars from discontinued makes, and how long after the make ended each model year was.
-- Concept: filtering on a joined table's column (mk.discontinued) and computing with columns from
-- two different tables (discontinued_year - year).
-- Result: Pontiac G8 GT 2009 and Solstice GXP 2009 (1 year before the end), Saab 9-3 Aero 2010 (1),
-- Saturn Sky Red Line 2008 (2).
-- expect: 4 rows
SELECT mk.name AS make, m.name AS model, my.year, mk.discontinued_year,
       mk.discontinued_year - my.year AS years_before_make_ended
FROM configurations c
JOIN trims t        ON c.trim_id = t.id
JOIN model_years my ON t.model_year_id = my.id
JOIN models m       ON my.model_id = m.id
JOIN makes mk       ON m.make_id = mk.id
WHERE mk.discontinued
ORDER BY mk.name, m.name;


-- Q7. Which cars lose the most value? Top 5 by percentage drop from MSRP to used value.
-- Concept: computed columns, ORDER BY an expression's alias, LIMIT.
-- 100.0 (not 100) forces decimal division; integer division would truncate.
-- expect: 5 rows
SELECT mk.name AS make, m.name AS model, my.year, p.msrp, p.used_market_value,
       ROUND(100.0 * (p.msrp - p.used_market_value) / p.msrp, 1) AS pct_value_lost
FROM configurations c
JOIN trims t        ON c.trim_id = t.id
JOIN model_years my ON t.model_year_id = my.id
JOIN models m       ON my.model_id = m.id
JOIN makes mk       ON m.make_id = mk.id
JOIN pricing p      ON p.configuration_id = c.id
ORDER BY pct_value_lost DESC, make, model
LIMIT 5;


-- Q8. Best average fuel economy in each body style (one winner per style).
-- Concept: window function. ROW_NUMBER() OVER (PARTITION BY ... ORDER BY ...) numbers rows within
-- each group without collapsing them like GROUP BY does; the outer query keeps rank 1.
-- A CTE (WITH ...) names an intermediate result so the query reads top to bottom.
-- The MPG here is the average of the city and highway ratings, the same integer formula as Car.getMpgAverage:
-- (city + highway) / 2. It is not EPA's official combined MPG, which comes only from a selected source record
-- (V5; see ARCHITECTURE.md). MPG can be missing since V5 (NULL = not assessed): the Tesla Model 3's old
-- "132 mpg" was MPGe, so the fixtures now leave it empty. Missing MPG is never ranked (a DESC sort would put
-- NULL first), so the WHERE clause keeps only cars with MPG.
-- expect: 9 rows
WITH ranked AS (
    SELECT t.body_style, mk.name AS make, m.name AS model, my.year,
           (cs.mpg_city + cs.mpg_highway) / 2 AS mpg_average,
           ROW_NUMBER() OVER (PARTITION BY t.body_style
                              ORDER BY (cs.mpg_city + cs.mpg_highway) / 2 DESC, mk.name, m.name) AS rank_in_style
    FROM configurations c
    JOIN trims t        ON c.trim_id = t.id
    JOIN model_years my ON t.model_year_id = my.id
    JOIN models m       ON my.model_id = m.id
    JOIN makes mk       ON m.make_id = mk.id
    JOIN car_specs cs   ON cs.configuration_id = c.id
    WHERE cs.mpg_city IS NOT NULL AND cs.mpg_highway IS NOT NULL
)
SELECT body_style, make, model, year, mpg_average
FROM ranked
WHERE rank_in_style = 1
ORDER BY mpg_average DESC, body_style;


-- Q9. Cars priced below their own make's average used price.
-- Concept: join a car to an aggregate of its group. The CTE computes one average per make;
-- joining it back lets each car be compared with its make's average.
-- expect: 13 rows
WITH make_avg AS (
    SELECT m.make_id, AVG(p.used_market_value) AS avg_used
    FROM configurations c
    JOIN trims t        ON c.trim_id = t.id
    JOIN model_years my ON t.model_year_id = my.id
    JOIN models m       ON my.model_id = m.id
    JOIN pricing p      ON p.configuration_id = c.id
    GROUP BY m.make_id
)
SELECT mk.name AS make, m.name AS model, my.year, p.used_market_value,
       ROUND(a.avg_used, 0) AS make_avg_used
FROM configurations c
JOIN trims t        ON c.trim_id = t.id
JOIN model_years my ON t.model_year_id = my.id
JOIN models m       ON my.model_id = m.id
JOIN makes mk       ON m.make_id = mk.id
JOIN pricing p      ON p.configuration_id = c.id
JOIN make_avg a     ON a.make_id = m.make_id
WHERE p.used_market_value < a.avg_used
ORDER BY mk.name, p.used_market_value;


-- Q10. Pairs of different models from the same make with the same body style.
-- Concept: self-join. The same tables are joined twice under different aliases (a, b).
-- "a.car_id < b.car_id" lists each pair once and never pairs a car with itself.
-- Result: Chevrolet Camaro SS/Corvette, Honda Accord/Civic, Jeep Grand Cherokee/Wrangler Rubicon,
-- Nissan 350Z/GT-R, Subaru Impreza/WRX, Toyota Camry/Corolla.
-- expect: 6 rows
WITH car AS (
    SELECT c.id AS car_id, mk.name AS make, m.name AS model, t.body_style
    FROM configurations c
    JOIN trims t        ON c.trim_id = t.id
    JOIN model_years my ON t.model_year_id = my.id
    JOIN models m       ON my.model_id = m.id
    JOIN makes mk       ON m.make_id = mk.id
)
SELECT a.make, a.body_style, a.model AS model_a, b.model AS model_b
FROM car a
JOIN car b ON b.make = a.make AND b.body_style = a.body_style AND a.car_id < b.car_id
ORDER BY a.make, a.body_style, model_a, model_b;


-- Q11. How many cars fall into each price band (by used value)?
-- Concept: CASE turns a number into a label; grouping by that label counts each band.
-- The band order is kept with a second CASE in ORDER BY (alphabetical order would be wrong).
-- expect: 4 rows
SELECT CASE
           WHEN p.used_market_value < 20000 THEN 'under $20k'
           WHEN p.used_market_value < 35000 THEN '$20k-$35k'
           WHEN p.used_market_value < 50000 THEN '$35k-$50k'
           ELSE '$50k and up'
       END AS price_band,
       COUNT(*) AS cars
FROM pricing p
GROUP BY price_band
ORDER BY MIN(p.used_market_value);


-- Q12. Preview of Stage 3: apply a user's requirements in SQL instead of in Java.
-- A sample user: budget up to $30,000, sedan/hatchback/SUV, at least 30 mpg (average of city and
-- highway ratings; missing MPG never qualifies), and the dealership policy (never Tesla). Price uses the
-- app's one price rule: MSRP if the model year is this year or later (still sold new), otherwise the used value.
-- Concept: everything CarFilter does in Java can be a WHERE clause, so the database returns only
-- matching cars. Stage 3 turns this into a parameterized query (values passed safely, not typed in).
-- The count depends on the current year (2026: 9 rows, from a $6,000 2014 Focus to a $28,000 RAV4),
-- so it has no "expect" line.
SELECT mk.name AS make, m.name AS model, my.year, t.trim_name AS trim, t.body_style,
       (cs.mpg_city + cs.mpg_highway) / 2 AS mpg_average,
       CASE WHEN my.year >= EXTRACT(YEAR FROM CURRENT_DATE) THEN p.msrp ELSE p.used_market_value END
           AS effective_price
FROM configurations c
JOIN trims t        ON c.trim_id = t.id
JOIN model_years my ON t.model_year_id = my.id
JOIN models m       ON my.model_id = m.id
JOIN makes mk       ON m.make_id = mk.id
JOIN car_specs cs   ON cs.configuration_id = c.id
JOIN pricing p      ON p.configuration_id = c.id
WHERE mk.name <> 'Tesla'
  AND t.body_style IN ('SEDAN', 'HATCHBACK', 'SUV')
  AND cs.mpg_city IS NOT NULL AND cs.mpg_highway IS NOT NULL AND (cs.mpg_city + cs.mpg_highway) / 2 >= 30
  AND CASE WHEN my.year >= EXTRACT(YEAR FROM CURRENT_DATE) THEN p.msrp ELSE p.used_market_value END <= 30000
ORDER BY effective_price;
