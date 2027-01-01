create schema reports;

-- One row for one order, with a time for everything that has happened. The events can come in any order, so nothing but
-- the key is sure.
create table reports.orders (
  order_id          bigint primary key,
  restaurant_id     bigint,
  restaurant_name   varchar(200),
  total             numeric(10, 2),
  received_at       timestamptz,
  paid_at           timestamptz,
  declined_at       timestamptz,
  accepted_at       timestamptz,
  ready_by          timestamptz,
  ready_at          timestamptz,
  courier_found_at  timestamptz,
  picked_up_at      timestamptz,
  delivered_at      timestamptz,
  cancelled_at      timestamptz,
  refund_refused_at timestamptz,
  -- a person has looked at the refused refund
  refund_done_at    timestamptz,
  refund_done_by    varchar(255)
);

create index on reports.orders (received_at);

-- Only this one time we read from the schemas of other modules, for the orders that are older than this table.
insert into reports.orders (order_id, restaurant_id, restaurant_name, total, received_at, ready_by, paid_at,
                            declined_at, accepted_at, ready_at, courier_found_at, picked_up_at, delivered_at,
                            cancelled_at, refund_refused_at)
select o.id, o.restaurant_id, o.restaurant_name, o.total, o.placed_at, o.ready_by,
       max(s.happened_at) filter (where s.step = 'PAID'),
       max(s.happened_at) filter (where s.step = 'PAYMENT_DECLINED'),
       max(s.happened_at) filter (where s.step = 'ACCEPTED'),
       max(s.happened_at) filter (where s.step = 'READY'),
       max(s.happened_at) filter (where s.step = 'COURIER_FOUND'),
       max(s.happened_at) filter (where s.step = 'ON_THE_WAY'),
       max(s.happened_at) filter (where s.step = 'DELIVERED'),
       max(s.happened_at) filter (where s.step = 'CANCELLED'),
       max(s.happened_at) filter (where s.step = 'MONEY_NOT_BACK')
from orders.orders o
left join tracking.steps s on s.order_id = o.id
group by o.id;
