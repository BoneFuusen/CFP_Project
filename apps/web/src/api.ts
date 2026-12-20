export const uid = (n: number) =>
  "00000000-0000-0000-0000-" + String(n).padStart(12, "0");
export const names = [
  "",
  "Анна",
  "Борис",
  "Ирина",
  "Олег",
  "Павел",
  "Мария",
  "Алексей",
  "Елена",
  "Оператор",
  "Тест",
];
export let directory: { id: string; name: string }[] = [];
export function setDirectory(user: User) {
  directory = [
    ...user.people,
    ...(user.demo
      ? names.slice(1, 9).map((name, i) => ({ name, id: uid(i + 1) }))
      : []),
  ];
}
export const nameOf = (id: string) =>
  directory.find((p) => p.id === id)?.name ??
  (id === uid(9) ? "Оператор" : "Участник");
export const roles = {
  speaker: "Спикер",
  reviewer: "Рецензент",
  chair: "Председатель ПК",
  operator: "Оператор",
};
export type Role = keyof typeof roles;
export type User = {
  name?: string;
  email?: string;
  demo: boolean;
  people: { id: string; name: string }[];
  id: string;
  rights: { edition: string; authority: Role }[];
};
export type Edition = {
  id: string;
  name: string;
  deadline: string;
  zone: string;
  formats: Record<string, number[]>;
};
export type List<T> = { items: T[]; total: number };
export class Failure extends Error {
  constructor(
    message: string,
    public fields: Record<string, string>,
    public status: number,
  ) {
    super(message);
  }
}
export async function api<T>(
  path: string,
  body?: unknown,
  version?: number,
): Promise<T> {
  const token = sessionStorage.token;
  const headers: Record<string, string> = {
    "Content-Type": "application/json",
    "Idempotency-Key": crypto.getRandomValues(new Uint32Array(4)).join("-"),
  };
  if (token) headers.Authorization = "Bearer " + token;
  if (version !== undefined) headers["If-Match"] = '"' + version + '"';
  const send = () =>
    fetch("/api/v1/" + path, {
      method:
        body === undefined ? "GET" : path.endsWith("/draft") ? "PUT" : "POST",
      body: JSON.stringify(body),
      headers,
    });
  const res = await send()
    .catch(send)
    .catch(() => {
      throw new Failure(
        "Нет соединения. Проверьте состояние заявки перед повтором",
        {},
        0,
      );
    });
  const data = await res.json().catch(() => {
    throw new Failure("Сервис временно недоступен", {}, res.status);
  });
  if (res.status === 401 && token && token === sessionStorage.token) {
    sessionStorage.clear();
    location.replace("/");
  }
  if (!res.ok) throw new Failure(data.message, data.fields, res.status);
  return data;
}
