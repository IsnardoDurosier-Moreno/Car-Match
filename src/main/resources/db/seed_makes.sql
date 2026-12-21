-- Seed data: makes (active + discontinued 2000s/2010s only)

INSERT INTO makes (name, discontinued, discontinued_year) VALUES
    ('Honda', FALSE, NULL),
    ('Toyota', FALSE, NULL),
    ('Ford', FALSE, NULL),
    ('Chevrolet', FALSE, NULL),
    ('BMW', FALSE, NULL),
    ('Mercedes-Benz', FALSE, NULL),
    ('Hyundai', FALSE, NULL),
    ('Kia', FALSE, NULL),
    ('Subaru', FALSE, NULL),
    ('Mazda', FALSE, NULL),
    ('Nissan', FALSE, NULL),
    ('Jeep', FALSE, NULL),
    ('Ram', FALSE, NULL),
    ('Porsche', FALSE, NULL),
    ('Audi', FALSE, NULL),
    ('Volkswagen', FALSE, NULL),
    ('Tesla', FALSE, NULL),
    ('Land Rover', FALSE, NULL),
    ('Dodge', FALSE, NULL),
    ('Pontiac', TRUE, 2010),
    ('Saturn', TRUE, 2010),
    ('Saab', TRUE, 2011)
ON CONFLICT (name) DO NOTHING;
