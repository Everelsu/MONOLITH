-- MONOLITH — серверная схема.
--
-- Главный тезис проекта проверяется прямо здесь: открыв эту базу с правами
-- администратора, вы увидите столбец `payload` с base64-мусором. Ключа,
-- которым он расшифровывается, на сервере нет и быть не может — он выводится
-- из мастер-пароля на устройстве.
--
-- Сервер не знает ни про папки, ни про теги, ни про типы записей: вся
-- структура зашифрована внутри payload. Он умеет ровно две вещи — хранить
-- шифроблобы и отдавать те из них, что изменились после указанного момента.
--
-- Применение: Supabase Dashboard → SQL Editor → выполнить целиком.

-- ─────────────────────────────────────────────────────────────────────────
-- Ключевой материал пользователя
-- ─────────────────────────────────────────────────────────────────────────

create table if not exists public.user_keys (
  user_id                    uuid primary key references auth.users(id) on delete cascade,

  -- Параметры KDF хранятся на сервере, чтобы вход с нового устройства
  -- не требовал угадывать, какими они были при регистрации.
  kdf_type                   text        not null default 'argon2id',
  kdf_memory                 int         not null default 65536,
  kdf_iterations             int         not null default 3,
  kdf_parallelism            int         not null default 2,

  -- User Key под ключом, выведенным из мастер-пароля.
  wrapped_user_key           text        not null,

  -- Он же под ключом восстановления. Два независимых пути к одному ключу:
  -- забытый мастер-пароль не означает потерю данных.
  recovery_wrapped_user_key  text,

  -- X25519. Публичный ключ открыт намеренно: чтобы поделиться записью,
  -- отправитель должен его получить.
  public_key                 text        not null,
  wrapped_private_key        text        not null,

  created_at                 timestamptz not null default now(),
  updated_at                 timestamptz not null default now()
);

-- ─────────────────────────────────────────────────────────────────────────
-- Записи
-- ─────────────────────────────────────────────────────────────────────────

create table if not exists public.items (
  -- Тот же UUID, что и в локальной базе. Идентификатор генерируется
  -- на клиенте: два устройства офлайн создают записи одновременно,
  -- и автоинкремент выдал бы им одинаковые id.
  id          uuid        primary key,
  user_id     uuid        not null references auth.users(id) on delete cascade,

  -- Вид объекта, но не его содержимое.
  type        text        not null default 'item'
                          check (type in ('item', 'folder', 'tag', 'link')),

  -- Формат `v1.<nonce_b64>.<ciphertext_b64>`. Версия читается до расшифровки,
  -- поэтому смена алгоритма не ломает старые записи.
  payload     text        not null,

  -- Item Key этой записи, завёрнутый User Key. Свой ключ на каждую запись
  -- нужен для шаринга: отдать получателю User Key значит отдать всё хранилище.
  wrapped_key text        not null,

  -- Растёт при каждой успешной записи. На нём держится обнаружение
  -- конфликтов: клиент отправляет ожидаемую версию, и если на сервере
  -- она уже выше, изменения не затираются молча.
  revision    bigint      not null default 1,

  updated_at  timestamptz not null default now(),

  -- Надгробие: физически строка не удаляется. Без этого удалённая
  -- на телефоне запись воскресала бы при синхронизации с планшета.
  deleted_at  timestamptz
);

-- Курсор синхронизации ходит по (user_id, updated_at) — под это и индекс.
create index if not exists items_user_updated_idx
  on public.items (user_id, updated_at);

-- ─────────────────────────────────────────────────────────────────────────
-- Совместный доступ
-- ─────────────────────────────────────────────────────────────────────────

create table if not exists public.item_shares (
  item_id      uuid        not null references public.items(id) on delete cascade,
  recipient_id uuid        not null references auth.users(id) on delete cascade,

  -- Item Key под общим секретом X25519 отправителя и получателя.
  -- Сервер за всю операцию не видит ни ключа записи, ни её содержимого.
  wrapped_key  text        not null,

  role         text        not null check (role in ('viewer', 'editor')),
  created_at   timestamptz not null default now(),

  primary key (item_id, recipient_id)
);

create index if not exists item_shares_recipient_idx
  on public.item_shares (recipient_id);

-- ─────────────────────────────────────────────────────────────────────────
-- Автоматическое обновление revision и updated_at
-- ─────────────────────────────────────────────────────────────────────────

-- Клиент не должен уметь выставить произвольные revision и updated_at:
-- иначе достаточно отправить заведомо большое число, чтобы затереть чужую
-- версию. Оба поля назначает сервер.
create or replace function public.bump_item_revision()
returns trigger
language plpgsql
as $$
begin
  if tg_op = 'UPDATE' then
    -- Оптимистическая блокировка: обновление проходит, только если клиент
    -- знал актуальную версию. Иначе строка остаётся нетронутой, клиент
    -- не получает её в ответе и понимает, что случился конфликт.
    if new.revision <> old.revision + 1 then
      return null;
    end if;
  end if;

  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists items_bump_revision on public.items;
create trigger items_bump_revision
  before insert or update on public.items
  for each row execute function public.bump_item_revision();

create or replace function public.touch_user_keys()
returns trigger
language plpgsql
as $$
begin
  new.updated_at := now();
  return new;
end;
$$;

drop trigger if exists user_keys_touch on public.user_keys;
create trigger user_keys_touch
  before update on public.user_keys
  for each row execute function public.touch_user_keys();

-- ─────────────────────────────────────────────────────────────────────────
-- Row Level Security
--
-- Разграничение доступа живёт в Postgres, а не в клиенте: проверку
-- в клиенте обходит любой, кто открыл сетевую консоль. Даже с публичным
-- anon-ключом чужие строки недостижимы.
-- ─────────────────────────────────────────────────────────────────────────

alter table public.user_keys   enable row level security;
alter table public.items       enable row level security;
alter table public.item_shares enable row level security;

-- Свой ключевой материал — только свой.
drop policy if exists "own keys" on public.user_keys;
create policy "own keys" on public.user_keys
  for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

-- Публичный ключ нужен любому, кто хочет поделиться записью. Отдельная
-- политика на чтение одной колонки в Postgres не выражается, поэтому
-- публичные ключи выдаёт представление ниже.
drop policy if exists "read own or shared items" on public.items;
create policy "read own or shared items" on public.items
  for select
  using (
    auth.uid() = user_id
    or exists (
      select 1 from public.item_shares s
      where s.item_id = items.id and s.recipient_id = auth.uid()
    )
  );

drop policy if exists "insert own items" on public.items;
create policy "insert own items" on public.items
  for insert
  with check (auth.uid() = user_id);

drop policy if exists "update own or editor" on public.items;
create policy "update own or editor" on public.items
  for update
  using (
    auth.uid() = user_id
    or exists (
      select 1 from public.item_shares s
      where s.item_id = items.id
        and s.recipient_id = auth.uid()
        and s.role = 'editor'
    )
  );

-- Физического удаления нет вовсе: клиент ставит deleted_at, и надгробие
-- остаётся. Политики на DELETE нет намеренно.

drop policy if exists "owner manages shares" on public.item_shares;
create policy "owner manages shares" on public.item_shares
  for all
  using (
    exists (
      select 1 from public.items i
      where i.id = item_shares.item_id and i.user_id = auth.uid()
    )
  )
  with check (
    exists (
      select 1 from public.items i
      where i.id = item_shares.item_id and i.user_id = auth.uid()
    )
  );

drop policy if exists "recipient reads own shares" on public.item_shares;
create policy "recipient reads own shares" on public.item_shares
  for select
  using (auth.uid() = recipient_id);

-- ─────────────────────────────────────────────────────────────────────────
-- Публичные ключи для шаринга
-- ─────────────────────────────────────────────────────────────────────────

-- Отдаёт только public_key и ничего больше: чтобы поделиться записью,
-- отправителю нужен открытый ключ получателя, а всё остальное из user_keys
-- его не касается.
create or replace view public.public_keys
with (security_invoker = off) as
  select user_id, public_key from public.user_keys;

grant select on public.public_keys to authenticated;

-- ─────────────────────────────────────────────────────────────────────────
-- Проверка тезиса
-- ─────────────────────────────────────────────────────────────────────────

-- Запрос для защиты. Выполнить с правами администратора и показать вывод:
-- ни одного читаемого пароля в базе нет.
--
--   select id, type, left(payload, 60) as payload, revision, updated_at
--   from public.items
--   limit 10;
