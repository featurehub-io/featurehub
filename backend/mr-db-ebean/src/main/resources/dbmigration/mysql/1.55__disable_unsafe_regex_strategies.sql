-- disable every strategy with a rule whose regular expression is too slow to check, and tell the people concerned
insert into fh_after_mig_job(id, completed, job_name) values (10, 0, 'disable-unsafe-regex-strategies');
