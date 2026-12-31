create schema reviews;

-- what can be reviewed. The other modules say it once, we remember it.
create table reviews.deliveries (
  order_id     bigint      primary key,
  delivered_at timestamptz not null
);

-- one review for one order, the key makes sure of it
create table reviews.reviews (
  order_id      bigint      primary key references reviews.deliveries (order_id),
  restaurant_id bigint      not null,
  stars         smallint    not null check (stars between 1 and 5),
  comment       varchar(500),
  created_at    timestamptz not null
);

create index on reviews.reviews (restaurant_id, created_at desc);
