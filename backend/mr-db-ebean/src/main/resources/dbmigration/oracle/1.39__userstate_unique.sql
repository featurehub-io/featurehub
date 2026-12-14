-- drop dependencies
delimiter $$
declare
  expected_error exception;
  pragma exception_init(expected_error, -2443);
begin
  execute immediate 'alter table fh_userstate drop constraint idx_user_state';
exception
  when expected_error then null;
end;
$$;
-- remove duplicate user state rows (issue #1225), keeping the most recently updated
delete from fh_userstate where id in (select id from (select distinct u.id from fh_userstate u where exists (select 1 from fh_userstate o where o.fk_person = u.fk_person and o.fk_app_id = u.fk_app_id and o.user_state = u.user_state and (o.when_updated > u.when_updated or (o.when_updated = u.when_updated and o.id > u.id)))) dups);
-- apply post alter
alter table fh_userstate add constraint idx_user_state_app unique (fk_person,fk_app_id,user_state);
