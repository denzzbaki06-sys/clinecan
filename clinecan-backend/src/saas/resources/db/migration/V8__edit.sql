create table edit_source (
  job uuid primary key references generation(id) on delete cascade,
  project_id uuid not null references project(id),
  revision bigint not null
);
