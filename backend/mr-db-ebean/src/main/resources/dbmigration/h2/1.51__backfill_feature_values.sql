-- give every feature a value in every environment that has none (data from before every feature had one there)
insert into fh_after_mig_job(id, completed, job_name) values (7, false, 'backfill-feature-values');
