-- Who waits for a courier. The old deliveries stay in the table, and we look for the next one while nobody else can.
create index on couriers.deliveries (state, ready_by);

-- The statement of a restaurant.
create index on reports.orders (restaurant_id, received_at);

-- The office asks for these two every ten seconds, and nearly every order is in neither of them.
create index on reports.orders (received_at)
  where received_at is not null and delivered_at is null and cancelled_at is null and declined_at is null;
create index on reports.orders (refund_refused_at)
  where refund_refused_at is not null and refund_done_at is null;
