create table payments.payments (
  id         uuid primary key,
  version    bigint         not null,
  reference  bigint         not null unique,
  amount     numeric(10, 2) not null,
  card_token varchar(200)   not null,
  state      varchar(20)    not null,
  charge_id  varchar(200)
);
