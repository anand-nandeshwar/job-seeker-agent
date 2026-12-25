-- Jobs taken from alert emails arrive without a description and are not scored until the user adds it.
alter table job_posting add column description_complete boolean not null default true;
