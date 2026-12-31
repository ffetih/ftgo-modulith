-- A copy: it stays as it was when the consumer ordered, like the prices.
-- Only this one time we read from the schema of another module, to fill the old rows.
alter table orders.orders add column restaurant_name varchar(200);
update orders.orders o set restaurant_name = r.name from restaurants.restaurants r where r.id = o.restaurant_id;
alter table orders.orders alter column restaurant_name set not null;

-- a courier wants to know if it makes sense to go to the restaurant
alter table couriers.deliveries add column food_ready boolean not null default false;
