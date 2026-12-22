-- apply changes
create table fh_saml_assertion (
  when_expires                  timestamptz not null,
  assertion_id                  varchar(400) not null,
  constraint pk_fh_saml_assertion primary key (assertion_id)
);

create table fh_saml_request (
  when_expires                  timestamptz not null,
  when_answered                 timestamptz,
  request_id                    varchar(255) not null,
  registration_id               varchar(100) not null,
  constraint pk_fh_saml_request primary key (request_id)
);

-- foreign keys and indices
create index if not exists idx_saml_assertion_expires on fh_saml_assertion (when_expires);
create index if not exists idx_saml_request_expires on fh_saml_request (when_expires);
