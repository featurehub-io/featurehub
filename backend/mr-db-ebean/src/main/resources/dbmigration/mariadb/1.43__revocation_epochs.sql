-- Each organisation and person counts the revocations that covered them, and a personal access token keeps both counts
-- from when it was created, so tokens from before a revocation can be told from later ones without comparing times.
alter table fh_organization add column revocation_epoch bigint default 0 not null;
alter table fh_person add column revocation_epoch bigint default 0 not null;
alter table fh_personal_access_token add column org_epoch bigint default 0 not null;
alter table fh_personal_access_token add column member_epoch bigint default 0 not null;
