-- What the user saves on the Settings page. Until then the values come from config/agent.yml.
create table app_setting (
  name varchar primary key,
  setting_value varchar not null
);
