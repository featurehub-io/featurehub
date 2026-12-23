-- move admin service account tokens out of the session table into legacy personal access tokens
insert into fh_after_mig_job(id, completed, job_name) values (6, 0, 'migrate-admin-service-account-tokens');
