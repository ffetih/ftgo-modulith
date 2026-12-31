-- user_id is the "sub" of the token. It stays the same when somebody changes the name or the e-mail address.
alter table consumers.consumers
  add column user_id varchar(255) not null unique;

alter table restaurants.restaurants
  add column manager_id varchar(255) not null;

alter table couriers.couriers
  add column user_id varchar(255) not null unique;

alter table payments.payments
  add column payer_id varchar(255) not null;
