create table social_invite (
    sender varchar(30) references social_profile(handle),
    recipient_hash varchar(64),
    sent_at timestamp with time zone not null,
    expires_at timestamp with time zone not null,
    resolved boolean not null default false,
    primary key(sender,recipient_hash)
);
create index social_invite_inbox on social_invite(recipient_hash,expires_at);
create index social_invite_expiry on social_invite(expires_at);

-- Once an owner claims their social profile these become normal follow edges.
create table social_store_follow (
    actor varchar(30) references social_profile(handle),
    company_id bigint references company(id),
    primary key(actor,company_id)
);
create index social_store_follow_company on social_store_follow(company_id);
