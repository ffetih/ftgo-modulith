alter table payments.payments
  add column confirmation_url text,
  add column confirm_by       timestamptz;

create unique index payments_charge_id_idx on payments.payments (charge_id);
create index payments_confirm_by_idx on payments.payments (confirm_by) where state = 'NEEDS_CONFIRMATION';
