-- apply alter tables
alter table fh_fv_version add f_key varchar2(255);
alter table fh_fv_version add v_type varchar2(7);
-- apply post alter
alter table fh_fv_version add constraint ck_fh_fv_version_v_type check ( v_type in ('BOOLEAN','STRING','NUMBER','JSON'));
