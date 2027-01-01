alter table reports.orders
  add column courier_id   bigint,
  add column courier_name varchar(100);

-- Only this one time we read from the schema of another module, for the orders that are older than these columns.
update reports.orders o
set courier_id = c.id, courier_name = c.first_name
from couriers.deliveries d
join couriers.couriers c on c.id = d.courier_id
where d.order_id = o.order_id;
