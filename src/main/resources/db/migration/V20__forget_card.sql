-- The token of the card is only for the payment itself. When that is over, we do not keep it.
alter table payments.payments alter column card_token drop not null;
update payments.payments set card_token = null
where state not in ('REQUESTED', 'NEEDS_CONFIRMATION', 'EXPIRING', 'CANCELLING');
