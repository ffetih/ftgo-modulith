-- A restaurant shows with a code that it can read the mails of its address. Nobody has done that until now.
alter table restaurants.restaurants
  add column contact_confirmed     boolean not null default false,
  add column contact_code          varchar(8),
  add column contact_code_id       uuid,
  add column contact_code_at       timestamptz,
  add column contact_code_attempts integer not null default 0;
