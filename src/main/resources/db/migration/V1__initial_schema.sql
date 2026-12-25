create table resume_version (
  id uuid primary key, original_filename varchar not null, sha256 varchar(64) not null unique,
  stored_path varchar not null, text_content varchar not null, profile_json varchar, roles_json varchar,
  change_summary varchar, active boolean not null, uploaded_at timestamp with time zone not null
);
create table company (
  id uuid primary key, name varchar not null, normalized_name varchar not null unique,
  origin varchar not null, source_references varchar, priority boolean not null,
  business_model varchar not null, model_verified boolean not null,
  tier integer, tier_justification varchar, tier_confidence varchar not null,
  quality_score double precision, quality_coverage double precision not null, assessment_json varchar,
  parent_company varchar, website varchar, careers_url varchar,
  board_provider varchar, board_slug varchar, board_verified boolean not null,
  discovery_reason varchar, first_seen_at timestamp with time zone not null, researched_at timestamp with time zone,
  last_search_status varchar, last_searched_at timestamp with time zone, last_match_count integer not null
);
create table job_posting (
  id uuid primary key, company_id uuid not null references company(id),
  source varchar not null, external_id varchar not null, board_slug varchar,
  title varchar not null, location varchar, remote boolean not null, url varchar not null,
  description varchar not null, content_hash varchar(64) not null, fingerprint varchar(64) not null,
  duplicate_of uuid references job_posting(id),
  salary_text varchar, salary_min_lpa double precision, salary_max_lpa double precision,
  posted_at timestamp with time zone, first_seen_at timestamp with time zone not null,
  last_verified_at timestamp with time zone, status varchar not null,
  analysis_json varchar, analysis_hash varchar(64), analysis_engine varchar,
  match_score double precision, overall_score double precision, score_json varchar,
  scored_resume_id uuid references resume_version(id),
  reported_state varchar, first_reported_at timestamp with time zone,
  unique (source, external_id)
);
create index idx_job_fingerprint on job_posting(fingerprint);
create index idx_job_rank on job_posting(status, overall_score);
create table job_application (
  id uuid primary key, job_id uuid not null unique references job_posting(id),
  -- One application per opportunity, whichever portal it was found on.
  fingerprint varchar(64) not null unique,
  status varchar not null, package_json varchar, package_hash varchar(64),
  resume_version_id uuid references resume_version(id), tailored_resume_path varchar,
  approved_at timestamp with time zone, approved_by varchar, approved_hash varchar(64),
  applied_at timestamp with time zone, confirmation varchar,
  recruiter_details varchar, interview_details varchar, notes varchar, follow_up_on date,
  created_at timestamp with time zone not null, updated_at timestamp with time zone not null,
  version bigint not null
);
create table application_event (
  id uuid primary key, application_id uuid not null references job_application(id),
  occurred_at timestamp with time zone not null, actor varchar not null,
  from_status varchar, to_status varchar not null, detail varchar
);
create table search_run (
  id uuid primary key, trigger_type varchar not null, mode varchar not null, status varchar not null,
  started_at timestamp with time zone not null, finished_at timestamp with time zone,
  phases_json varchar, coverage_json varchar, stats_json varchar, report_markdown varchar, error varchar
);
create index idx_run_started on search_run(started_at);
