-- A single assignment can move in place, retaining dates and suspension state.
update company_license set license_id=(select id from license where code='SERVICES')
where license_id=(select id from license where code='ENTERTAINMENT' and active)
and company_id not in (select cl.company_id from company_license cl join license l
                      on l.id=cl.license_id where l.code='SERVICES');

-- Two independent terms cannot be represented by one continuous date range.
-- Only existing overlapping license holders get a supplemental Services term.
create table migrated_service_term (
    company_id bigint primary key references company(id),
    start_at timestamp with time zone not null,
    end_at timestamp with time zone,
    superseded boolean default false not null
);
insert into migrated_service_term(company_id,start_at,end_at)
select cl.company_id,cl.start_at,cl.end_at from company_license cl
join license l on l.id=cl.license_id
where l.code='ENTERTAINMENT' and l.active and cl.status='ACTIVE'
and (cl.end_at is null or cl.end_at>current_timestamp);

update license set active=false, features=JSON '[]' where code='ENTERTAINMENT';

create or replace view active_license as
select cl.company_id,l.code,l.name,l.features from company_license cl join license l on l.id=cl.license_id
where cl.status='ACTIVE' and l.active and cl.start_at<=current_timestamp
and (cl.end_at is null or cl.end_at>current_timestamp)
union all
select t.company_id,l.code,l.name,l.features from migrated_service_term t
join license l on l.code='SERVICES' and l.active
where not t.superseded and t.start_at<=current_timestamp and (t.end_at is null or t.end_at>current_timestamp);
