-- disable every strategy with a rule whose regular expression is too slow to check, and tell the people concerned
insert into fh_after_mig_job(id, completed, job_name) values (10, false, 'disable-unsafe-regex-strategies');
