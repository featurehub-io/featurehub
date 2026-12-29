-- apply alter tables
alter table fh_fv_version add column if not exists f_key varchar;
alter table fh_fv_version add column if not exists v_type varchar(7);
-- apply post alter
alter table fh_fv_version add constraint ck_fh_fv_version_v_type check ( v_type in ('BOOLEAN','STRING','NUMBER','JSON'));
