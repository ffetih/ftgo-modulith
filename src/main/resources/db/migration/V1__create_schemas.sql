-- One schema for each module. A module reads and writes only its own.
-- The names are plural, because "order" is a reserved word in SQL.
create schema consumers;
create schema restaurants;
create schema payments;
create schema orders;
create schema couriers;
create schema tracking;
