-- A token's scopes become plain text (names separated by spaces), with no constraint on the values, so a new scope
-- needs no migration. They are copied from scope, which goes with its check constraint.
-- A token always belongs to an organisation: one without could never be used, so any such row is deleted.
delete from fh_personal_access_token where fk_organization is null;
alter table fh_personal_access_token modify fk_organization varchar(40) not null;
alter table fh_personal_access_token add column scopes varchar(500);
update fh_personal_access_token set scopes = lower(scope);
alter table fh_personal_access_token modify scopes varchar(500) not null;
alter table fh_personal_access_token drop column scope;
