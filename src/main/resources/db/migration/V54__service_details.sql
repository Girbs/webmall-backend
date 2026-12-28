alter table product add column duration_minutes integer check(duration_minutes>0);
alter table product add column service_location varchar(160);
