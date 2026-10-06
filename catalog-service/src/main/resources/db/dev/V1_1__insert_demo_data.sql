-- Demo data for local development. Flyway runs this folder (db/dev) only with the "dev" profile.
-- Version 1.1: it runs right after V1 (the tables), and any later schema migration changes it like real data.

INSERT INTO category (name)
VALUES ('Books'), ('Electronics'), ('Games'), ('Home & Kitchen'), ('Sports');

-- Every product names its category; the JOIN below turns the name into the generated category id.
-- Within a category, the products are listed from oldest to newest.
-- days_old spreads created_at over the past year, so sorting by createdAt shows a real order.
-- Each category has one product with stock 0, and some prices repeat (to see the stable sort in action).
INSERT INTO product (name, description, price, stock, category_id, created_at)
SELECT p.name, p.description, p.price, p.stock, c.id, now() - p.days_old * INTERVAL '1 day'
FROM (VALUES
    ('Books', 'Clean Code', 'A handbook of agile software craftsmanship', 39.90, 25, 320),
    ('Books', 'Effective Java', 'Best practices for the Java platform', 45.00, 18, 290),
    ('Books', 'Designing Data-Intensive Applications', 'The big ideas behind reliable, scalable systems', 49.90, 12, 260),
    ('Books', 'Domain-Driven Design', 'Tackling complexity in the heart of software', 54.00, 7, 230),
    ('Books', 'Spring in Action', 'Covers Spring Framework and Spring Boot', 44.99, 20, 200),
    ('Books', 'Kafka: The Definitive Guide', 'Real-time data and stream processing at scale', 42.50, 9, 170),
    ('Books', 'Refactoring', 'Improving the design of existing code', 47.00, 0, 140),
    ('Books', 'The Pragmatic Programmer', 'Your journey to mastery', 39.90, 30, 110),
    ('Books', 'Building Microservices', 'Designing fine-grained systems', 46.50, 14, 80),
    ('Books', 'SQL Performance Explained', 'Everything developers need to know about SQL performance', 29.90, 11, 50),
    ('Books', 'Java Concurrency in Practice', 'Writing correct and fast concurrent code', 49.90, 5, 20),
    ('Books', 'Release It!', 'Design and deploy production-ready software', 37.00, 16, 5),

    ('Electronics', 'Wireless Mouse', 'Silent clicks, 18 months of battery life', 24.99, 60, 310),
    ('Electronics', 'Mechanical Keyboard', 'Brown switches, aluminium frame', 89.50, 15, 280),
    ('Electronics', 'USB-C Charger 65 W', 'Two ports, fast charging', 29.99, 40, 250),
    ('Electronics', 'Noise-Cancelling Headphones', 'Over-ear, 30 hours of battery life', 199.00, 8, 220),
    ('Electronics', '27-inch 4K Monitor', 'IPS panel, USB-C power delivery', 349.00, 6, 190),
    ('Electronics', 'HD Webcam', '1080p with built-in microphone', 49.90, 22, 160),
    ('Electronics', 'Bluetooth Speaker', 'Waterproof, 12 hours of playback', 59.00, 35, 130),
    ('Electronics', 'Portable SSD 1 TB', 'USB-C, up to 1050 MB/s', 99.00, 0, 100),
    ('Electronics', 'USB-C Hub', 'Seven ports including HDMI and Ethernet', 39.99, 27, 70),
    ('Electronics', 'Smartwatch', 'Heart rate, GPS, 7 days of battery life', 149.00, 10, 40),
    ('Electronics', 'Wireless Earbuds', 'Bluetooth 5.3, 24 hours with the case', 79.00, 19, 15),
    ('Electronics', 'Laptop Stand', 'Aluminium, adjustable height', 34.90, 31, 2),

    ('Games', 'Chess Set', 'Wooden, tournament size', 59.00, 6, 300),
    ('Games', 'Catan', 'The classic trading and building game', 39.99, 14, 270),
    ('Games', 'Ticket to Ride', 'Cross-country train adventure', 44.99, 9, 240),
    ('Games', 'Carcassonne', 'Tile-laying game for 2-5 players', 29.99, 17, 210),
    ('Games', 'Jigsaw Puzzle 1000 Pieces', 'Mountain lake landscape', 19.99, 25, 180),
    ('Games', 'Rubik''s Cube', '3x3 speed edition', 12.50, 40, 150),
    ('Games', 'Uno', 'Fast card game for the whole family', 9.99, 50, 120),
    ('Games', 'Pandemic', 'Cooperative game: save the world together', 39.99, 0, 90),
    ('Games', 'Dixit', 'Storytelling game with dreamlike cards', 34.90, 8, 60),
    ('Games', 'Codenames', 'Party word game for 4-8 players', 19.99, 21, 30),
    ('Games', 'Backgammon Set', 'Folding wooden case', 49.00, 5, 10),
    ('Games', 'Dominoes', 'Double six, in a wooden box', 14.90, 30, 1),

    ('Home & Kitchen', 'Ceramic Mug', '350 ml, dishwasher safe', 9.90, 80, 330),
    ('Home & Kitchen', 'Cast Iron Pan 28 cm', 'Pre-seasoned, works on induction', 54.90, 12, 295),
    ('Home & Kitchen', 'French Press', '1 litre, borosilicate glass', 27.50, 23, 265),
    ('Home & Kitchen', 'Chef''s Knife', '20 cm, stainless steel', 69.00, 9, 235),
    ('Home & Kitchen', 'Bamboo Cutting Board', 'Large, with juice groove', 24.90, 30, 205),
    ('Home & Kitchen', 'Electric Kettle', '1.7 litres, temperature control', 49.90, 14, 175),
    ('Home & Kitchen', 'Glass Teapot', 'With removable infuser', 22.00, 0, 145),
    ('Home & Kitchen', 'Salad Bowl', 'Olive wood, 28 cm', 34.00, 7, 115),
    ('Home & Kitchen', 'Spice Rack', 'With 16 glass jars', 39.00, 11, 85),
    ('Home & Kitchen', 'Kitchen Scale', 'Digital, up to 5 kg', 19.90, 26, 55),
    ('Home & Kitchen', 'Coffee Grinder', 'Burr grinder, 15 settings', 89.00, 6, 25),
    ('Home & Kitchen', 'Storage Containers', 'Set of 5, glass with lids', 29.90, 18, 3),

    ('Sports', 'Yoga Mat', '6 mm, non-slip', 29.90, 40, 315),
    ('Sports', 'Running Shoes', 'Lightweight and breathable', 119.00, 12, 285),
    ('Sports', 'Water Bottle', '750 ml, insulated steel', 24.90, 55, 255),
    ('Sports', 'Dumbbell Set', '2 x 10 kg, adjustable', 79.00, 8, 225),
    ('Sports', 'Football', 'Size 5, match quality', 34.90, 20, 195),
    ('Sports', 'Hiking Backpack', '30 litres, rain cover included', 89.00, 10, 165),
    ('Sports', 'Jump Rope', 'Ball bearings, adjustable length', 12.90, 45, 135),
    ('Sports', 'Tennis Racket', 'Graphite, 300 g', 139.00, 0, 105),
    ('Sports', 'Cycling Gloves', 'Gel padding, breathable', 24.90, 22, 75),
    ('Sports', 'Resistance Bands', 'Set of 5 strengths', 19.90, 33, 45),
    ('Sports', 'Foam Roller', '45 cm, for muscle recovery', 27.00, 17, 12),
    ('Sports', 'Camping Tent', 'For 2 people, 2.1 kg', 149.00, 4, 4)
) AS p (category, name, description, price, stock, days_old)
JOIN category c ON c.name = p.category
-- Without ORDER BY, the JOIN may return rows in any order, and the ids would not follow this file
ORDER BY c.id, p.days_old DESC;
