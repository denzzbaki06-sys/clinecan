update credit_pack set title='Starter', price_kurus=9990 where sku='START';
update credit_pack set price_kurus=24990 where sku='PLUS';
update credit_pack set price_kurus=54990 where sku='PRO';

create table tariff (
 tier text primary key,
 uncached integer not null check(uncached between 1 and 100000),
 cached integer not null check(cached between 0 and uncached),
 emitted integer not null check(emitted between 1 and 200000)
);
insert into tariff values ('ECONOMY',750,75,4500),('ADVANCED',2500,250,15000);
alter table generation add column uncached int, add column cached int, add column emitted int;
alter table account add column manual_limits boolean not null default false;
update account set manual_limits=true where daily_limit<>10 or monthly_limit<>100;
create view package_limits as
 select a.id, case when manual_limits then daily_limit else greatest(daily_limit,paid) end daily,
 case when manual_limits then monthly_limit else greatest(monthly_limit,paid) end monthly, paid
 from account a cross join lateral (
   select coalesce(sum(credits),0)::bigint paid from payment_order
   where owner=a.id and state in ('PAID','REFUND_PENDING')
 ) p;
alter table system_budget add column server_kurus int not null default 0,
 add column commission_bp int not null default 300, add column fx_bp int not null default 100;
