-- A token's scopes become plain text (names separated by spaces), with no constraint on the values, so a new scope
-- needs no migration. They are copied from scope, which goes with its check constraint.
-- A token always belongs to an organisation: one without could never be used, so any such row is deleted.
delete from fh_personal_access_token where fk_organization is null;
alter table fh_personal_access_token modify fk_organization not null;
alter table fh_personal_access_token add scopes varchar2(500);
update fh_personal_access_token set scopes = lower(scope);
alter table fh_personal_access_token modify scopes not null;
alter table fh_personal_access_token drop constraint ck_fh_prsnl_ccss_tkn_scp;
alter table fh_personal_access_token drop column scope;
