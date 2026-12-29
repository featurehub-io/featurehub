-- A directory group's mappings have a version of their own, so a superuser's save of them made from an older list is
-- refused rather than putting back a mapping someone removed meanwhile. The identity provider's changes don't touch it.
alter table fh_directory_group add column if not exists mappings_version bigint default 0 not null;
