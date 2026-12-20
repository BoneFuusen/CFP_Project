import { Committee, Discussion, Operator } from "./committee";
import { useState, ReactNode } from "react";
import { Link, Route, Routes, useParams, useNavigate } from "react-router-dom";
import { useQuery, useMutation, useQueryClient } from "@tanstack/react-query";
import {
  api,
  User,
  Role,
  List,
  Edition,
  Failure,
  uid,
  nameOf,
  directory,
} from "./api";

export type Context = { user: User; role: Role; ed: Edition };
export type Content = {
  title?: string;
  abstract?: string;
  audience?: string;
  format?: string;
  durationMinutes?: number;
  authorIds: string[];
};
export type Card = {
  id: string;
  ownerId: string;
  status: string;
  aggregateVersion: number;
  version: number;
  content: Content;
  requestId?: string;
  reservation?: string;
  publicFeedback?: string;
  count?: number;
  quorum?: number;
};
export type Revision = {
  id: string;
  proposalId: string;
  reason: string;
  status: string;
  currentContent: Content;
  proposedContent: Content;
  comment?: string;
  aggregateVersion: number;
};
export const labels: Record<string, string> = {
  DRAFT: "Черновик",
  SUBMITTED: "На рассмотрении",
  ACCEPTED: "Принята",
  REJECTED: "Отклонена",
  CONFIRMED: "Участие подтверждено",
  DECLINED: "Отказ от участия",
  WITHDRAWN: "Отозвана",
  OPEN: "Ожидает согласования",
  APPROVE: "Правка принята",
  REJECT: "Правка отклонена",
  ACTIVE: "Активно",
  COI: "Конфликт интересов",
  RECUSED: "Самоотвод",
  CLOSED: "Закрыто",
  PENDING: "Согласование решения",
  COMPLETED: "Решение зафиксировано",
  FAILED: "Решение не принято",
  CANCELLED: "Операция отменена",
};
export const sub = "submission/proposals",
  rev = "review/proposals";
export function useData<T>(path: string, enabled = true, interval = 3000) {
  return useQuery({
    queryKey: [path],
    queryFn: () => api<T>(path),
    enabled,
    refetchInterval: interval,
    staleTime: interval > 3000 ? interval : 0,
  });
}
export function useSend() {
  const cache = useQueryClient();
  const [done, setDone] = useState("");
  const mutation = useMutation({
    mutationFn: ({
      path,
      body,
      v,
    }: {
      path: string;
      body: unknown;
      v?: number;
      after?: (value: Card) => void;
    }) => api<Card>(path, body, v),
    onMutate: () => setDone(""),
    onSuccess: (result, input) => {
      setDone("Сохранено");
      cache.invalidateQueries();
      input.after?.(result);
    },
  });
  const err = mutation.error as Failure | null;
  return {
    send: (
      path: string,
      body: unknown = {},
      v?: number,
      after?: (r: Card) => void,
    ) => mutation.mutate({ path, body, v, after }),
    busy: mutation.isPending,
    fields: err?.fields ?? {},
    note: err ? (
      <p role="alert">
        {err.message}{" "}
        <button onClick={() => cache.invalidateQueries()}>
          Обновить данные
        </button>
      </p>
    ) : (
      <span role="status">{mutation.isPending ? "Отправляем…" : done}</span>
    ),
  };
}
export function Load({
  query,
  children,
}: {
  query: { isPending: boolean; error: Error | null; refetch: () => unknown };
  children?: ReactNode;
}) {
  return query.error ? (
    <p role="alert">
      {query.error.message}{" "}
      <button onClick={() => query.refetch()}>Повторить</button>
    </p>
  ) : query.isPending ? (
    <p>Загрузка…</p>
  ) : (
    <>{children}</>
  );
}
export function Snapshot({ c }: { c: Content }) {
  return (
    <article>
      <h3>{c.title || "Без названия"}</h3>
      <p>{c.abstract}</p>
      <p>Для кого · {c.audience || "—"}</p>
      <small>
        {c.format === "TALK"
          ? "Доклад"
          : c.format === "WORKSHOP"
            ? "Мастер-класс"
            : "—"}{" "}
        · {c.durationMinutes ?? "—"} мин · {c.authorIds.map(nameOf).join(", ")}
      </small>
    </article>
  );
}
export function Workspace(ctx: Context) {
  if (ctx.role === "operator") return <Operator />;
  return (
    <Routes>
      <Route path="/" element={<Queue {...ctx} />} />
      <Route path="/card/:id" element={<Detail {...ctx} />} />
    </Routes>
  );
}
function Queue(ctx: Context) {
  const { role, ed } = ctx;
  const [status, filter] = useState(""),
    [q, search] = useState(""),
    [page, setPage] = useState(0);
  const { send, busy, note } = useSend();
  const go = useNavigate();
  const speaker = role === "speaker";
  const [archive, setArchive] = useState(false);
  const list = useData<List<Card>>(
    (speaker ? sub : rev) +
      "?editionId=" +
      ed.id +
      "&status=" +
      status +
      "&q=" +
      encodeURIComponent(q) +
      "&page=" +
      page +
      (speaker ? "&archive=" + archive : ""),
    role !== "operator",
  );
  const items = list.data?.items;
  return (
    <>
      <div className="bar">
        <h1>
          {speaker
            ? "Мои заявки"
            : role === "chair"
              ? "Очередь заявок"
              : "Мои назначения"}
        </h1>
        {speaker && (
          <>
            <button
              className="ghost"
              onClick={() => {
                setArchive(!archive);
                setPage(0);
                filter("");
              }}
            >
              {archive ? "Активные" : "Архив"}
            </button>
            <button
              disabled={
                busy ||
                (!archive && !!list.data?.total) ||
                Date.now() >= Date.parse(ed.deadline)
              }
              onClick={() =>
                send(sub, { editionId: ed.id }, undefined, (r) =>
                  go("/card/" + r.id),
                )
              }
            >
              Создать заявку
            </button>
          </>
        )}
      </div>
      {note}
      <div className="bar">
        <input
          aria-label="Поиск"
          placeholder="Поиск по названию"
          value={q}
          onChange={(e) => {
            search(e.target.value);
            setPage(0);
          }}
        />
        <select
          aria-label="Состояние"
          value={status}
          onChange={(e) => {
            filter(e.target.value);
            setPage(0);
          }}
        >
          <option value="">Все состояния</option>
          {(role === "reviewer"
            ? ["ACTIVE", "COI", "RECUSED", "CLOSED"]
            : speaker
              ? archive
                ? ["WITHDRAWN", "DECLINED", "REJECTED"]
                : ["DRAFT", "SUBMITTED", "ACCEPTED", "CONFIRMED"]
              : Object.keys(labels).slice(1, 7)
          ).map((k) => (
            <option value={k} key={k}>
              {labels[k]}
            </option>
          ))}
        </select>
      </div>
      <Load query={list}>
        {items?.length ? (
          items.map((c) => (
            <Link className="row" key={c.id} to={"/card/" + c.id}>
              <div>
                <small>
                  {labels[c.status]} · v{c.version}
                </small>
                <h3>{c.content.title || "Без названия"}</h3>
                {nameOf(c.ownerId)}
              </div>
              <b>
                {c.quorum ? c.count + "/" + c.quorum + " оценок" : "Открыть"} →
              </b>
            </Link>
          ))
        ) : (
          <article>Здесь пока нет заявок</article>
        )}
        {page > 0 && <button onClick={() => setPage(page - 1)}>Назад</button>}
        {(list.data?.total ?? 0) > (page + 1) * 20 && (
          <button onClick={() => setPage(page + 1)}>Далее</button>
        )}
      </Load>
    </>
  );
}
function Detail(ctx: Context) {
  const { id } = useParams();
  const query = useData<Card>((ctx.role === "speaker" ? sub : rev) + "/" + id);
  const c = query.data;
  return (
    <>
      <Link to="/">← К списку</Link>
      <Load query={query}>
        {c && (
          <section key={c.id}>
            <small>
              {labels[c.status]} · Версия {c.version}
            </small>
            <h1>{c.content.title || "Новая заявка"}</h1>
            {ctx.role === "speaker" ? (
              <Speaker {...ctx} c={c} />
            ) : (
              <Committee {...ctx} c={c} />
            )}
          </section>
        )}
      </Load>
    </>
  );
}
function Speaker({ ed, c }: Context & { c: Card }) {
  const path = sub + "/" + c.id;
  const history = useData<
    List<{ content: Content; version: number; created: string }>
  >(path + "/versions?size=100");
  const requests = useData<List<Revision>>(
    "submission/revision-requests?size=100&editionId=" + ed.id,
  );
  const { send, busy, note } = useSend();
  const action = (a: string) => send(path + "/" + a, {}, c.aggregateVersion);
  return (
    <>
      {c.publicFeedback && (
        <article>
          <h3>Решение ПК</h3>
          {c.publicFeedback}
        </article>
      )}
      {c.reservation ? (
        <p>Синхронизация решения…</p>
      ) : (
        <>
          {["SUBMITTED", "DRAFT"].includes(c.status) && !c.requestId ? (
            <Editor key={c.version} ed={ed} card={c} />
          ) : (
            <Snapshot c={c.content} />
          )}
          <div className="bar">
            {c.status === "SUBMITTED" && (
              <button
                className="danger"
                disabled={busy}
                onClick={() =>
                  confirm("Отозвать заявку без возможности восстановления?") &&
                  action("withdraw")
                }
              >
                Отозвать
              </button>
            )}
            {c.status === "ACCEPTED" && (
              <button disabled={busy} onClick={() => action("confirm")}>
                Подтвердить участие
              </button>
            )}
            {["ACCEPTED", "CONFIRMED"].includes(c.status) && (
              <button
                className="danger"
                disabled={busy}
                onClick={() =>
                  confirm("Отказаться от участия?") && action("decline")
                }
              >
                Отказаться
              </button>
            )}
            {note}
          </div>
        </>
      )}
      {requests.data?.items
        .filter((r) => r.proposalId === c.id)
        .map((r) => (
          <article key={r.id}>
            <b>{labels[r.status]}</b>
            <p>
              {r.reason} {r.comment}
            </p>
            <Snapshot c={r.proposedContent} />
          </article>
        ))}
      {c.version > 0 && <Discussion c={c} speaker />}
      {c.version > 0 && (
        <details>
          <summary>История и сравнение версий</summary>
          <Load query={history}>
            <div className="grid">
              {history.data?.items.map((h) => (
                <div key={h.version}>
                  v{h.version} · {new Date(h.created).toLocaleString("ru")}
                  <Snapshot c={h.content} />
                </div>
              ))}
            </div>
          </Load>
        </details>
      )}
    </>
  );
}
function Editor({ ed, card }: { ed: Edition; card: Card }) {
  const [base, setBase] = useState(card.aggregateVersion);
  const [c, set] = useState(card.content),
    [reason, why] = useState("");
  const { send, note, busy, fields } = useSend();
  const draft = card.status === "DRAFT",
    late = !draft && Date.now() >= Date.parse(ed.deadline);
  const save = (a: string) =>
    send(
      sub + "/" + card.id + "/" + a,
      a === "revision-requests"
        ? { baseVersion: card.version, proposedContent: c, reason }
        : c,
      base,
      (result) => setBase(result.aggregateVersion),
    );
  return (
    <article>
      {card.aggregateVersion > base && (
        <p role="alert">
          Сохранённая карточка изменилась.{" "}
          <button
            onClick={() => {
              set(card.content);
              setBase(card.aggregateVersion);
            }}
          >
            Загрузить сохранённые поля
          </button>
        </p>
      )}
      {(["title", "abstract", "audience"] as const).map((key, i) => {
        const Field = i === 1 ? "textarea" : "input";
        return (
          <label key={key}>
            {["Название", "Тезисы", "Целевая аудитория"][i]}
            <Field
              value={c[key] ?? ""}
              onChange={(e) => set({ ...c, [key]: e.target.value })}
            />
            <em>{fields[key]}</em>
          </label>
        );
      })}
      <div className="bar">
        <label>
          Формат
          <select
            value={c.format ?? ""}
            onChange={(e) =>
              set({ ...c, format: e.target.value, durationMinutes: undefined })
            }
          >
            <option value="">Выберите формат</option>
            {Object.keys(ed.formats).map((k) => (
              <option key={k} value={k}>
                {k === "TALK" ? "Доклад" : "Мастер-класс"}
              </option>
            ))}
          </select>
          <em>{fields.format}</em>
        </label>
        <label>
          Длительность
          <select
            value={c.durationMinutes ?? ""}
            onChange={(e) =>
              set({ ...c, durationMinutes: Number(e.target.value) })
            }
          >
            <option value="">Минуты</option>
            {ed.formats[c.format ?? ""]?.map((n) => (
              <option key={n}>{n}</option>
            ))}
          </select>
          <em>{fields.durationMinutes}</em>
        </label>
      </div>
      <fieldset disabled={!draft}>
        <legend>Авторы</legend>
        {directory.map(({ name: n, id }) => {
          return (
            <label key={id}>
              <input
                type="checkbox"
                disabled={id === card.ownerId}
                checked={c.authorIds.includes(id)}
                onChange={(e) =>
                  set({
                    ...c,
                    authorIds: e.target.checked
                      ? [...c.authorIds, id]
                      : c.authorIds.filter((a) => a !== id),
                  })
                }
              />
              {n}
            </label>
          );
        })}
      </fieldset>
      {late && (
        <label>
          Причина поздней правки
          <textarea value={reason} onChange={(e) => why(e.target.value)} />
          <em>{fields.reason}</em>
        </label>
      )}
      <details>
        <summary>Предпросмотр</summary>
        <Snapshot c={c} />
      </details>
      <div className="bar">
        {draft && (
          <button
            disabled={busy}
            className="ghost"
            onClick={() => save("draft")}
          >
            Сохранить черновик
          </button>
        )}
        <button
          disabled={busy}
          onClick={() =>
            save(draft ? "submit" : late ? "revision-requests" : "versions")
          }
        >
          {draft
            ? "Подать заявку"
            : late
              ? "Запросить правку"
              : "Сохранить новую версию"}
        </button>
        {note}
      </div>
    </article>
  );
}
