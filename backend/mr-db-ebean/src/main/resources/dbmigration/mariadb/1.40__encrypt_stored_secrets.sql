-- encrypt webhook and system config secrets stored in plain text
insert into fh_after_mig_job(id, completed, job_name) values (5, 0, 'encrypt-stored-webhook-secrets');
