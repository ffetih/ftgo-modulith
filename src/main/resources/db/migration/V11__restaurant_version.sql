alter table restaurants.restaurants
  add column version bigint not null default 0;
