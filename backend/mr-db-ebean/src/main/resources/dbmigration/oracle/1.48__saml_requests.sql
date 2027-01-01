-- apply changes
create table fh_saml_assertion (
  assertion_id                  varchar2(400) not null,
  when_expires                  timestamp not null,
  constraint pk_fh_saml_assertion primary key (assertion_id)
);

create table fh_saml_request (
  request_id                    varchar2(255) not null,
  registration_id               varchar2(100) not null,
  when_expires                  timestamp not null,
  when_answered                 timestamp,
  constraint pk_fh_saml_request primary key (request_id)
);

-- foreign keys and indices
create index idx_saml_assertion_expires on fh_saml_assertion (when_expires);
create index idx_saml_request_expires on fh_saml_request (when_expires);
