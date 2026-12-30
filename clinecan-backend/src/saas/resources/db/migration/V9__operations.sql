alter table project add column erased boolean not null default false;
alter table system_budget add column paused boolean not null default false;
create index edit_source_project on edit_source(project_id, revision);
