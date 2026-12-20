import { FormEvent, useState, ReactNode } from "react";
import { useNavigate } from "react-router-dom";
import { User, api, setDirectory } from "./api";
import { Snapshot, Content, Load, useSend, useData } from "./workspace";
import { mailLabels } from "./committee";
import { useMutation, useQueryClient } from "@tanstack/react-query";

type Conference = {
  id: string;
  name: string;
  description: string;
  venue: string;
  starts: string;
  zone: string;
  deadline: string;
  organizer?: string;
  price: number;
  capacity: number;
  free: number;
};
type Ticket = {
  id: string;
  edition: string;
  status: string;
  amount: number;
  expires: string;
  name?: string;
};
type Directory = {
  events: Conference[];
  tickets: Ticket[];
  notices: { id: number; message: string; created: string }[];
  deliveries: { kind: string; id: string; proposal: string }[];
};
type Slot = {
  id: string;
  content: Content;
  ownerId: string;
  room?: string;
  begins?: string;
  published: boolean;
  curator?: string;
  rehearsal?: string;
  material?: string;
};
const states: Record<string, string> = {
  ISSUED: "Билет выдан",
  RESERVED: "Ожидает оплаты",
  CHECKED_IN: "Вход отмечен",
  CANCELLED: "Отменён",
  REFUNDED: "Возврат выполнен",
  EXPIRED: "Бронь истекла",
};
const sections = {
  catalog: "Конференции",
  tickets: "Мои билеты",
  cfp: "Доклады",
  organize: "Организатор",
  inbox: "Уведомления",
  profile: "Аккаунт",
};
type Section = keyof typeof sections;
const date = (value: string, zone?: string) =>
  new Date(value).toLocaleString("ru", {
    timeZone: zone,
    dateStyle: "long",
    timeStyle: "short",
  });
const local = (value: string) => {
  const d = new Date(value);
  return new Date(+d - d.getTimezoneOffset() * 60000)
    .toISOString()
    .slice(0, 19);
};
const iso = (value: string) => new Date(value).toISOString();
function fields(e: FormEvent<HTMLFormElement>) {
  e.preventDefault();
  return Object.fromEntries(new FormData(e.currentTarget)) as Record<
    string,
    string
  >;
}
function cfp(id: string, role: string) {
  sessionStorage.section = "cfp";
  sessionStorage.edition = id;
  sessionStorage.role = role;
  location.assign("/");
}
export function Platform({
  user,
  children,
}: {
  user: User;
  children: ReactNode;
}) {
  const [tab, select] = useState<Section>(
    (location.pathname.startsWith("/card/")
      ? "cfp"
      : (sessionStorage.section as Section)) || "catalog",
  );
  const [phrase, search] = useState("");
  const catalogEnabled =
    !!user.email && ["catalog", "tickets", "organize"].includes(tab);
  const ticketsEnabled =
    !!user.email && (tab === "catalog" || tab === "tickets");
  const inboxEnabled = !!user.email && tab === "inbox";
  const catalog = useData<Pick<Directory, "events">>(
    "conferences/catalog",
    catalogEnabled,
    15000,
  );
  const tickets = useData<Pick<Directory, "tickets">>(
    "conferences?section=tickets",
    ticketsEnabled,
    tab === "tickets" ? 10000 : 30000,
  );
  const inbox = useData<Pick<Directory, "notices" | "deliveries">>(
    "conferences?section=inbox",
    inboxEnabled,
    10000,
  );
  const directory = inboxEnabled
    ? inbox
    : ticketsEnabled && (tickets.error || tickets.isPending)
      ? tickets
      : catalog;
  const { send, busy, note } = useSend();
  const d: Directory = {
    events: catalog.data?.events ?? [],
    tickets: tickets.data?.tickets ?? [],
    notices: inbox.data?.notices ?? [],
    deliveries: inbox.data?.deliveries ?? [],
  };
  const navigate = useNavigate();
  function go(t: Section) {
    sessionStorage.section = t;
    open("");
    navigate("/", { replace: true });
    select(t);
  }
  const [opened, open] = useState("");
  const needsNames = !!user.email && (tab === "cfp" || !!opened);
  const full = useData<User>("auth/me", needsNames, 60000);
  if (full.data) setDirectory(full.data);
  if (!user.email) return <>{children}</>;
  return (
    <>
      <nav className="sections">
        {(Object.keys(sections) as Section[]).map((t) => (
          <button
            key={t}
            aria-pressed={t === tab}
            className={t === tab ? "" : "ghost"}
            onClick={() => go(t)}
          >
            {sections[t]}
          </button>
        ))}
      </nav>
      {tab === "cfp" ? (
        <Load query={full}>{children}</Load>
      ) : tab === "profile" ? (
        <Profile user={user} />
      ) : (
        <Load query={directory}>
          {d && (
            <>
              {tab === "catalog" && (
                <>
                  <div className="bar">
                    <h1>Конференции</h1>
                    <input
                      aria-label="Поиск конференций"
                      placeholder="Название или место"
                      value={phrase}
                      onChange={(e) => search(e.target.value)}
                    />
                  </div>
                  {!d.events.some((c) =>
                    (c.name + " " + c.venue)
                      .toLowerCase()
                      .includes(phrase.toLowerCase()),
                  ) && <p>Конференции не найдены</p>}
                  {d.events
                    .filter((c) =>
                      (c.name + " " + c.venue)
                        .toLowerCase()
                        .includes(phrase.toLowerCase()),
                    )
                    .map((c) => {
                      const own = c.organizer === user.id;
                      const ticket = d.tickets.find(
                        (t) =>
                          c.id === t.edition &&
                          ["RESERVED", "ISSUED", "CHECKED_IN"].includes(
                            t.status,
                          ),
                      );
                      return (
                        <article key={c.id} className="event">
                          <small>
                            {date(c.starts, c.zone)} · {c.zone} · {c.venue}
                          </small>
                          <h2>{c.name}</h2>
                          <p>{c.description}</p>
                          <p>
                            {c.price
                              ? c.price + " ₽ · учебная оплата"
                              : "Бесплатно"}{" "}
                            · Свободно мест {c.free} из {c.capacity}
                          </p>
                          <small>Заявки до {date(c.deadline, c.zone)}</small>
                          <div className="bar">
                            {ticket ? (
                              <button onClick={() => go("tickets")}>
                                {states[ticket.status]}
                              </button>
                            ) : (
                              <button
                                disabled={
                                  busy ||
                                  !c.free ||
                                  Date.parse(c.starts) <= Date.now()
                                }
                                onClick={() =>
                                  send(
                                    "conferences/" + c.id + "/book",
                                    {},
                                    undefined,
                                    () => go("tickets"),
                                  )
                                }
                              >
                                {c.price ? "Забронировать" : "Получить билет"}
                              </button>
                            )}
                            <button
                              className="ghost"
                              onClick={() => open(opened === c.id ? "" : c.id)}
                            >
                              Программа
                            </button>
                            <button
                              className="ghost"
                              onClick={() =>
                                cfp(c.id, own ? "chair" : "speaker")
                              }
                            >
                              {own ? "Заявки ПК" : "Мои доклады"}
                            </button>
                            {user.rights.some(
                              (r) =>
                                r.edition === c.id &&
                                r.authority === "reviewer",
                            ) && (
                              <button onClick={() => cfp(c.id, "reviewer")}>
                                Рецензирование
                              </button>
                            )}
                          </div>
                          {opened === c.id && <Program c={c} admin={false} />}
                        </article>
                      );
                    })}
                </>
              )}
              {tab === "tickets" && (
                <>
                  <h1>Мои билеты</h1>
                  {!d.tickets.length && (
                    <article>
                      Билетов пока нет. Выберите конференцию в каталоге.
                    </article>
                  )}
                  {d.tickets.map((t) => {
                    const c = d.events.find((c) => c.id === t.edition);
                    if (!c)
                      return (
                        <article key={t.id}>
                          Обновляем сведения о конференции…
                        </article>
                      );
                    const path = "conferences/tickets/" + t.id + "/";
                    return (
                      <article key={t.id}>
                        <small>
                          {states[t.status]} · {t.amount} ₽
                        </small>
                        <h2>{c.name}</h2>
                        <p>
                          {date(c.starts, c.zone)} · {c.zone} · {c.venue}
                        </p>
                        <code>{t.id}</code>
                        {t.status === "RESERVED" && (
                          <p>
                            Бронь до {date(t.expires)}. Тестовая оплата без
                            списания денег.
                          </p>
                        )}
                        <div className="bar">
                          {t.status === "RESERVED" && (
                            <button
                              disabled={busy}
                              onClick={() => send(path + "pay")}
                            >
                              Оплатить в тестовом режиме
                            </button>
                          )}
                          {["ISSUED", "RESERVED"].includes(t.status) && (
                            <button
                              disabled={busy}
                              className="danger"
                              onClick={() =>
                                confirm(
                                  "Отменить участие и освободить место?",
                                ) && send(path + "cancel")
                              }
                            >
                              {t.amount && t.status === "ISSUED"
                                ? "Оформить тестовый возврат"
                                : "Отменить регистрацию"}
                            </button>
                          )}
                        </div>
                      </article>
                    );
                  })}
                </>
              )}
              {tab === "organize" && (
                <>
                  <h1>Мои конференции</h1>
                  <CreateEvent />
                  {d.events
                    .filter((c) => c.organizer === user.id)
                    .map((c) => (
                      <details
                        key={c.id}
                        onToggle={(e) => {
                          if (e.currentTarget.open) open(c.id);
                          else open((old) => (old === c.id ? "" : old));
                        }}
                        open={opened === c.id}
                      >
                        <summary>
                          {c.name} · {c.capacity - c.free}/{c.capacity} мест
                        </summary>
                        {opened === c.id && <Team c={c} />}
                      </details>
                    ))}
                </>
              )}
              {tab === "inbox" && (
                <>
                  <h1>Уведомления</h1>
                  {!d.notices.length && !d.deliveries.length && (
                    <p>Сообщений пока нет</p>
                  )}
                  {d.notices.map((n) => (
                    <article key={n.id}>
                      <small>{date(n.created)}</small>
                      <p>{n.message}</p>
                    </article>
                  ))}
                  {d.deliveries.map((m) => (
                    <article key={m.id}>
                      {mailLabels[m.kind] ?? m.kind} · заявка {m.proposal}
                    </article>
                  ))}
                </>
              )}
              <div className="notice">{note}</div>
            </>
          )}
        </Load>
      )}
    </>
  );
}
function CreateEvent() {
  const { send, busy, note } = useSend();
  return (
    <details>
      <summary>Создать конференцию</summary>
      <form
        onSubmit={(e) => {
          const form = e.currentTarget,
            b = fields(e);
          send(
            "conferences",
            {
              ...b,
              price: Number(b.price),
              capacity: Number(b.capacity),
              starts: iso(b.starts),
              deadline: iso(b.deadline),
            },
            undefined,
            () => form.reset(),
          );
        }}
      >
        <label>
          Название конференции
          <input name="name" required />
        </label>
        <label>
          Описание
          <textarea name="description" required />
        </label>
        <label>
          Место или онлайн-площадка
          <input name="venue" required />
        </label>
        <small>
          Время вводится в зоне вашего устройства ·{" "}
          {Intl.DateTimeFormat().resolvedOptions().timeZone}
        </small>
        <div className="bar">
          <label>
            Срок подачи
            <input type="datetime-local" name="deadline" required />
          </label>
          <label>
            Начало конференции
            <input type="datetime-local" name="starts" required />
          </label>
        </div>
        <label>
          Часовой пояс для показа
          <input
            name="zone"
            defaultValue={Intl.DateTimeFormat().resolvedOptions().timeZone}
            required
          />
        </label>
        <div className="bar">
          <label>
            Количество мест
            <input
              name="capacity"
              type="number"
              min="1"
              defaultValue="100"
              required
            />
          </label>
          <label>
            Стоимость в рублях
            <input
              name="price"
              type="number"
              min="0"
              defaultValue="0"
              required
            />
          </label>
        </div>
        <button disabled={busy}>Опубликовать конференцию</button>
        {note}
      </form>
    </details>
  );
}
function Team({ c }: { c: Conference }) {
  const path = "conferences/" + c.id;
  const team = useData<{
    reviewers: { id: string; name: string }[];
    attendees: Ticket[];
  }>(path + "/team");
  const { send, busy, note } = useSend();
  return (
    <Load query={team}>
      <div className="bar">
        <button onClick={() => cfp(c.id, "chair")}>Перейти к заявкам ПК</button>
      </div>
      <h2>Рецензенты</h2>
      {team.data?.reviewers.map((a) => <p key={a.id}>{a.name}</p>)}
      <form
        className="bar"
        onSubmit={(e) => {
          const form = e.currentTarget;
          send(path + "/reviewers", fields(e), undefined, () => form.reset());
        }}
      >
        <input
          placeholder="Почта зарегистрированного пользователя"
          aria-label="Почта рецензента"
          required
          type="email"
          name="email"
        />
        <button disabled={busy}>Добавить рецензента</button>
      </form>
      <h2>Участники</h2>
      {!team.data?.attendees.length && <p>Выданных билетов пока нет</p>}
      {team.data?.attendees.map((t) => (
        <div key={t.id} className="row">
          <div>
            {t.name}
            <br />
            <code>{t.id}</code>
          </div>
          {t.status === "CHECKED_IN" ? (
            "Вход отмечен"
          ) : (
            <button
              disabled={busy}
              onClick={() => send("conferences/tickets/" + t.id + "/check-in")}
            >
              Отметить вход
            </button>
          )}
        </div>
      ))}
      {note}
      <h2>Подготовка докладов</h2>
      <Program c={c} admin />
    </Load>
  );
}
function Program({ c, admin }: { c: Conference; admin: boolean }) {
  const path = "conferences/" + c.id + "/program";
  const slots = useData<Slot[]>(path, true, admin ? 3000 : 15000);
  const { send, busy, note } = useSend();
  return (
    <Load query={slots}>
      {!slots.data?.length && (
        <p>
          {admin
            ? "Пока нет подтверждённых докладов"
            : "Расписание ещё не опубликовано"}
        </p>
      )}
      {slots.data?.map((s) => (
        <div key={s.id} className="entry">
          <Snapshot c={s.content} />
          <p>
            {s.published ? "Опубликовано" : "На подготовке"}{" "}
            {s.begins && date(s.begins, c.zone)} · {s.room}
          </p>
          {admin ? (
            <form
              onSubmit={(e) => {
                const b = fields(e);
                send(path + "/" + s.id, {
                  ...b,
                  published: !!b.published,
                  begins: iso(b.begins),
                  rehearsal: b.rehearsal ? iso(b.rehearsal) : "",
                });
              }}
            >
              <small>
                Введите время по часам устройства. Продолжительность конференции
                — сутки.
              </small>
              <label>
                Зал
                <input name="room" required defaultValue={s.room ?? ""} />
              </label>
              <label>
                Начало доклада
                <input
                  name="begins"
                  type="datetime-local"
                  step="1"
                  required
                  defaultValue={local(s.begins ?? c.starts)}
                />
              </label>
              <label>
                Куратор
                <input name="curator" defaultValue={s.curator ?? ""} />
              </label>
              <label>
                Прогон
                <input
                  type="datetime-local"
                  name="rehearsal"
                  defaultValue={
                    s.rehearsal ? local(s.rehearsal).slice(0, 16) : ""
                  }
                />
              </label>
              <label>
                Материалы и примечания
                <textarea name="material" defaultValue={s.material ?? ""} />
              </label>
              <label>
                <input
                  type="checkbox"
                  name="published"
                  defaultChecked={s.published}
                />{" "}
                Опубликовать в программе
              </label>
              <button disabled={busy}>Сохранить слот</button>
            </form>
          ) : (
            <>
              {s.curator && <p>Куратор · {s.curator}</p>}
              {s.rehearsal && <p>Прогон · {date(s.rehearsal, c.zone)}</p>}
              {s.material && <p>{s.material}</p>}
            </>
          )}
        </div>
      ))}
      {note}
    </Load>
  );
}
function Profile({ user }: { user: User }) {
  const cache = useQueryClient();
  const save = useMutation({
    mutationFn: (b: Record<string, string>) => api("auth/profile", b),
    onSuccess: () => cache.invalidateQueries(),
  });
  return (
    <>
      <h1>Аккаунт</h1>
      <article>
        <p>{user.email}</p>
        <form
          onSubmit={(e) => {
            const form = e.currentTarget;
            save.mutate(fields(e), { onSuccess: () => form.reset() });
          }}
        >
          <label>
            Имя и фамилия
            <input
              name="name"
              defaultValue={user.name}
              required
              maxLength={80}
            />
          </label>
          <label>
            Текущий пароль
            <input
              type="password"
              name="password"
              autoComplete="current-password"
              required
            />
          </label>
          <label>
            Новый пароль · необязательно
            <input
              type="password"
              name="replacement"
              autoComplete="new-password"
              minLength={12}
              maxLength={256}
            />
          </label>
          <button disabled={save.isPending}>Сохранить профиль</button>
          {save.error && <p role="alert">{save.error.message}</p>}
          {save.isSuccess && <p>Профиль сохранён</p>}
        </form>
      </article>
    </>
  );
}
