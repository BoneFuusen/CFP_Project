import { useState } from "react";
import {
  Card,
  Context,
  Revision,
  labels,
  Snapshot,
  sub,
  rev,
  Load,
  useData,
  useSend,
  Content,
} from "./workspace";
import { List, nameOf } from "./api";
type Assignment = {
  id: string;
  status: string;
  reviewerId: string;
  reason?: string;
  acknowledged?: boolean;
};
type Subject = Card & {
  operationId?: string;
  pending?: string;
  assignments: Assignment[];
  conflicts?: Assignment[];
};
type Review = {
  id: string;
  reviewerId: string;
  justification: string;
  scores: Record<string, number>;
  version: number;
};
type Message = { id: string; text: string; answer?: string };
type Operation = { status: string; reason?: string; publicFeedback: string };
const criteria = {
  relevance: "Актуальность",
  depth: "Глубина",
  clarity: "Ясность",
};
export function Committee({ c, ed, role }: Context & { c: Card }) {
  const card = c as Subject;
  const chair = role === "chair";
  const path = rev + "/" + card.id;
  const reviews = useData<List<Review>>(path + "/reviews?size=100");
  const candidates = useData<List<{ id: string }>>(
    "review/reviewers?editionId=" + ed.id + "&proposalId=" + c.id,
    chair,
  );
  const revisions = useData<List<Revision>>(
    "submission/revision-requests?status=OPEN&editionId=" + ed.id,
    chair,
  );
  const request = revisions.data?.items.find((r) => r.proposalId === c.id);
  const operation = useData<Operation>(
    "review/operations/" + card.operationId,
    chair && !!card.operationId,
  );
  const source = useData<Card>(sub + "/" + c.id, chair && !!card.operationId);
  const { send, note, busy } = useSend();
  const [comment, setComment] = useState(""),
    [feedback, setFeedback] = useState(""),
    [outcome, choose] = useState("ACCEPTED");
  const active = card.assignments.find((a) => a.status === "ACTIVE");
  const open = c.status === "SUBMITTED",
    editable = open && !card.pending;
  const decide = editable && !request && Number(c.count) >= Number(c.quorum);
  return (
    <>
      <Snapshot c={c.content} />
      {chair && (
        <>
          {request && (
            <article>
              <h2>Поздняя правка</h2>
              <p>{request.reason}</p>
              <div className="grid">
                <div>
                  Сейчас
                  <Snapshot c={request.currentContent} />
                </div>
                <div>
                  Предложено
                  <Snapshot c={request.proposedContent} />
                </div>
              </div>
              <label>
                Комментарий к правке
                <input
                  value={comment}
                  onChange={(e) => setComment(e.target.value)}
                />
              </label>
              <div className="bar">
                {["APPROVE", "REJECT"].map((r) => (
                  <button
                    key={r}
                    disabled={busy || !editable}
                    onClick={() =>
                      send(
                        "submission/revision-requests/" +
                          request.id +
                          "/resolve",
                        { result: r, comment },
                        request.aggregateVersion,
                      )
                    }
                  >
                    {r === "APPROVE" ? "Одобрить правку" : "Отклонить правку"}
                  </button>
                ))}
              </div>
            </article>
          )}
          <article>
            <h2>
              Рецензенты · {c.count}/{c.quorum}
            </h2>
            {card.assignments.map((a) => (
              <p key={a.id}>
                <b>{nameOf(a.reviewerId)}</b> · {labels[a.status]} {a.reason}
              </p>
            ))}
            {card.conflicts
              ?.filter((a) => !a.acknowledged)
              .map((a) => (
                <button
                  key={a.id}
                  disabled={!editable || busy}
                  onClick={() =>
                    send(
                      "review/conflicts/" + a.id + "/acknowledge",
                      {},
                      c.aggregateVersion,
                    )
                  }
                >
                  Ознакомлен с конфликтом · {nameOf(a.reviewerId)}
                </button>
              ))}
            {editable && (
              <Load query={candidates}>
                <div className="bar">
                  {candidates.data?.items.map((a) => (
                    <button
                      key={a.id}
                      className="ghost"
                      disabled={busy}
                      onClick={() =>
                        send(
                          path + "/assignments",
                          { reviewerId: a.id },
                          c.aggregateVersion,
                        )
                      }
                    >
                      Назначить · {nameOf(a.id)}
                    </button>
                  ))}
                </div>
              </Load>
            )}
          </article>
        </>
      )}
      {!chair &&
        (active && open ? (
          <Assessment key={c.version} c={card} assignment={active} />
        ) : (
          <p>Оценивание закрыто</p>
        ))}
      <article>
        <h2>{chair ? "Все оценки" : "Мои оценки"}</h2>
        <Load query={reviews}>
          {reviews.data?.items.length
            ? reviews.data.items.map((r) => (
                <div className="entry" key={r.id}>
                  <b>
                    {nameOf(r.reviewerId)} · v{r.version}
                  </b>
                  <p>
                    {Object.entries(criteria)
                      .map(([k, name]) => name + " " + r.scores[k])
                      .join(" · ")}
                  </p>
                  {r.justification}
                </div>
              ))
            : "Оценок пока нет"}
        </Load>
      </article>
      {(chair || active) && <Discussion c={card} />}
      {chair && (
        <article>
          <h2>Решение ПК</h2>
          {card.operationId && (
            <Load query={operation}>
              <p>
                {labels[operation.data?.status ?? ""]} ·{" "}
                {operation.data?.reason || operation.data?.publicFeedback}
              </p>
              {operation.data?.status === "PENDING" && (
                <p>Можно вернуться позже. Состояние обновится автоматически.</p>
              )}
              {operation.data?.status === "COMPLETED" &&
                source.data?.status === "SUBMITTED" && (
                  <p>Синхронизация с кабинетом спикера…</p>
                )}
            </Load>
          )}
          {open && (
            <>
              <label>
                Итог
                <select
                  value={outcome}
                  onChange={(e) => choose(e.target.value)}
                >
                  <option value="ACCEPTED">Принять</option>
                  <option value="REJECTED">Отклонить</option>
                </select>
              </label>
              <label>
                Публичный комментарий
                <textarea
                  value={feedback}
                  onChange={(e) => setFeedback(e.target.value)}
                />
              </label>
              <button
                disabled={busy || !decide || !feedback.trim()}
                onClick={() =>
                  send(
                    path + "/decision",
                    { version: c.version, outcome, publicFeedback: feedback },
                    c.aggregateVersion,
                  )
                }
              >
                Зафиксировать решение
              </button>
              {!decide && (
                <p>
                  {request
                    ? "Сначала разрешите правку"
                    : card.pending
                      ? "Операция выполняется"
                      : "Оценок для решения недостаточно"}
                </p>
              )}
            </>
          )}
        </article>
      )}
      <div className="notice">{note}</div>
    </>
  );
}
function Assessment({ c, assignment }: { c: Subject; assignment: Assignment }) {
  const { send, busy, note } = useSend();
  const [scores, rate] = useState<Record<string, number>>({
    relevance: 3,
    depth: 3,
    clarity: 3,
  });
  const [justification, explain] = useState(""),
    [reason, setReason] = useState("");
  const path = "review/assignments/" + assignment.id + "/";
  return (
    <article>
      <h2>Оценка версии {c.version}</h2>
      <div className="bar">
        {Object.entries(criteria).map(([key, name]) => (
          <label key={key}>
            {name}
            <select
              value={scores[key]}
              onChange={(e) =>
                rate({ ...scores, [key]: Number(e.target.value) })
              }
            >
              {[1, 2, 3, 4, 5].map((i) => (
                <option key={i}>{i}</option>
              ))}
            </select>
          </label>
        ))}
      </div>
      <label>
        Обоснование
        <textarea
          value={justification}
          onChange={(e) => explain(e.target.value)}
        />
      </label>
      <button
        disabled={busy || !!c.pending || !justification.trim()}
        onClick={() =>
          send(
            path + "reviews",
            { version: c.version, scores, justification },
            c.aggregateVersion,
            () => explain(""),
          )
        }
      >
        Отправить оценку
      </button>
      {note}
      <details>
        <summary>Конфликт интересов или самоотвод</summary>
        <label>
          Причина
          <input value={reason} onChange={(e) => setReason(e.target.value)} />
        </label>
        <div className="bar">
          <button
            className="danger"
            disabled={busy || !reason.trim()}
            onClick={() => send(path + "coi", { reason }, c.aggregateVersion)}
          >
            Заявить конфликт
          </button>
          <button
            className="ghost"
            disabled={busy}
            onClick={() =>
              send(path + "recuse", { reason }, c.aggregateVersion)
            }
          >
            Самоотвод
          </button>
        </div>
      </details>
    </article>
  );
}
export function Discussion({
  c,
  speaker = false,
}: {
  c: Card;
  speaker?: boolean;
}) {
  const path = rev + "/" + c.id;
  const questions = useData<List<Message> & { aggregateVersion: number }>(
    path + "/questions?size=100",
  );
  const notes = useData<List<Message>>(path + "/comments?size=100", !speaker);
  const active = c.status === "SUBMITTED";
  return (
    <article>
      <h2>Вопросы спикеру</h2>
      <Load query={questions}>
        {questions.data?.items.length
          ? questions.data.items.map((q) => (
              <div key={q.id} className="entry">
                <b>{q.text}</b>
                {q.answer ? (
                  <p>{q.answer}</p>
                ) : speaker && active ? (
                  <Write
                    label="Ответить"
                    path={"review/questions/" + q.id + "/answer"}
                    v={questions.data.aggregateVersion}
                  />
                ) : (
                  <p>Без ответа</p>
                )}
              </div>
            ))
          : "Вопросов нет"}
      </Load>
      {!speaker && (
        <>
          {active && (
            <Write
              label="Задать вопрос"
              path={path + "/questions"}
              v={c.aggregateVersion}
            />
          )}
          <h2>Закрытое обсуждение</h2>
          <Load query={notes}>
            {notes.data?.items.map((m) => <p key={m.id}>{m.text}</p>)}
          </Load>
          {active && (
            <Write
              label="Добавить заметку"
              path={path + "/comments"}
              v={c.aggregateVersion}
            />
          )}
        </>
      )}
    </article>
  );
}
function Write({ path, label, v }: { path: string; label: string; v: number }) {
  const [text, set] = useState("");
  const { send, note, busy } = useSend();
  return (
    <div className="bar">
      <input
        aria-label={label}
        placeholder={label}
        value={text}
        onChange={(e) => set(e.target.value)}
      />
      <button
        disabled={busy || !text.trim()}
        onClick={() => send(path, { text }, v, () => set(""))}
      >
        {label}
      </button>
      {note}
    </div>
  );
}
type Demo = {
  catalog: boolean;
  mail: boolean;
  editions: { id: string; name: string; deadline: string }[];
  slots: { proposalId: string; snapshot: Content }[];
  deliveries: {
    id: string;
    recipient: string;
    kind: string;
    attempts: number;
    delivered: boolean;
  }[];
  attempts: { id: number; time: string; message: string; success: boolean }[];
};
export const mailLabels: Record<string, string> = {
  RevisionRequested: "Запрос правки",
  RevisionResolved: "Результат правки",
  ReviewerAssigned: "Новое назначение",
  ConflictDeclared: "Конфликт интересов",
  ReviewerRecused: "Самоотвод",
  QuorumReached: "Кворум достигнут",
  DecisionRecorded: "Решение ПК",
  ParticipationConfirmed: "Участие подтверждено",
  SpeakerDeclined: "Отказ спикера",
};
export function Operator() {
  const query = useData<Demo>("demo");
  const d = query.data;
  const { send, busy, note } = useSend();
  return (
    <Load query={query}>
      {d && (
        <>
          <h1>Управление стендом</h1>
          <div className="bar">
            <button
              disabled={busy}
              onClick={() => send("demo", { mail: !d.mail })}
            >
              {d.mail ? "Отключить" : "Включить"} почту
            </button>
            <button
              disabled={busy}
              onClick={() => send("demo", { catalog: !d.catalog })}
            >
              {d.catalog ? "Отключить" : "Включить"} каталог
            </button>
            {note}
          </div>
          {d.editions.map((e) => {
            const open = Date.parse(e.deadline) > Date.now();
            return (
              <div className="row" key={e.id}>
                {e.name}
                <button
                  className="ghost"
                  disabled={busy}
                  onClick={() => send("demo", { editionId: e.id, open: !open })}
                >
                  {open ? "Закрыть" : "Открыть"} приём
                </button>
              </div>
            );
          })}
          <h2>Слоты программы · {d.slots.length}</h2>
          {d.slots.map((s) => (
            <Snapshot key={s.proposalId} c={s.snapshot} />
          ))}
          <h2>Доставка писем</h2>
          {!d.deliveries.length && <p>Журнал пуст</p>}
          {d.deliveries.map((m) => (
            <details key={m.id}>
              <summary>
                {mailLabels[m.kind] ?? m.kind} · {nameOf(m.recipient)} ·{" "}
                {m.delivered ? "Доставлено" : "Ожидает доставки"} · попыток{" "}
                {m.attempts}
              </summary>
              {d.attempts
                .filter((a) => a.message === m.id)
                .map((a) => (
                  <p key={a.id}>
                    {new Date(a.time).toLocaleString("ru")} ·{" "}
                    {a.success ? "Успех" : "Ошибка"}
                  </p>
                ))}
            </details>
          ))}
        </>
      )}
    </Load>
  );
}
