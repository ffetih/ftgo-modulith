-- Where a restaurant wants to get its statements. Only the restaurant itself sees it.
alter table restaurants.restaurants add column contact_email varchar(320);

-- which statements the other modules already know about
create table reports.statements (
  restaurant_id bigint      not null,
  month         date        not null,
  announced_at  timestamptz not null,
  primary key (restaurant_id, month)
);

create schema notifications;

create table notifications.statement_mails (
  id              uuid         primary key,
  restaurant_id   bigint       not null,
  restaurant_name varchar(200) not null,
  month           date         not null,
  zone            varchar(50)  not null,
  recipient       varchar(320),
  state           varchar(20)  not null,
  created_at      timestamptz  not null,
  sent_at         timestamptz,
  problem         text
);

create index on notifications.statement_mails (created_at desc);
