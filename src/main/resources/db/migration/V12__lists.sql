-- "my orders", "my restaurants" and "my deliveries" look for these columns
create index on orders.orders (consumer_id, id);
create index on orders.orders (restaurant_id, id);
create index on restaurants.restaurants (manager_id);
create index on couriers.deliveries (courier_id, order_id);
