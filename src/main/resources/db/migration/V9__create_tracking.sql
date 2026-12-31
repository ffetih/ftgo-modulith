create table tracking.steps (
  order_id    bigint      not null,
  step        varchar(30) not null,
  detail      text,
  happened_at timestamptz not null,
  primary key (order_id, step)
);
