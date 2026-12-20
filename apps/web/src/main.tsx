import { Workspace } from "./workspace";
import { Platform } from "./platform";
import { useState, FormEvent } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, Link } from "react-router-dom";
import {
  QueryClient,
  QueryClientProvider,
  useQuery,
  useMutation,
} from "@tanstack/react-query";
import {
  api,
  uid,
  names,
  roles,
  nameOf,
  setDirectory,
  User,
  Edition,
  List,
  Role,
} from "./api";
import "./style.css";
const client = new QueryClient({ defaultOptions: { queries: { retry: 1 } } });
function loginAs(token: string) {
  client.clear();
  sessionStorage.clear();
  if (token) sessionStorage.token = token;
  location.replace("/");
}
function Login() {
  const [mode, change] = useState<"login" | "register" | "demo">("login");
  const [error, setError] = useState("");
  const config = useQuery({
    queryKey: ["config"],
    queryFn: () => api<{ demo: boolean }>("auth/config"),
  });
  const login = useMutation({
    mutationFn: ({ path, data }: { path: string; data: unknown }) =>
      api<{ token: string }>("auth/" + path, data),
    onSuccess: (r) => loginAs(r.token),
  });
  const register = mode === "register";
  function switchMode(next: typeof mode) {
    change(next);
    login.reset();
    setError("");
  }
  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const data = Object.fromEntries(new FormData(e.currentTarget));
    if (register && data.password !== data.confirm) {
      setError("Пароли не совпадают");
      return;
    }
    delete data.confirm;
    setError("");
    login.mutate({ path: mode, data });
  }
  return (
    <>
      <header>
        <Link to="/">Трибуна</Link>
        <span>ИТ-конференции</span>
      </header>
      <main className="login">
        {mode !== "demo" ? (
          <div className="authLayout">
            <div className="intro">
              <small>ПЛАТФОРМА КОНФЕРЕНЦИЙ</small>
              <h1>
                Встречайтесь.
                <br />
                Делитесь опытом.
              </h1>
              <p>
                Выберите конференцию, предложите доклад и следите за решением
                программного комитета в личном кабинете.
              </p>
            </div>
            <article className="authCard">
              <h2>{register ? "Регистрация" : "Вход в аккаунт"}</h2>
              <form key={mode} onSubmit={submit}>
                {register && (
                  <label>
                    Имя и фамилия
                    <input
                      autoComplete="name"
                      name="name"
                      maxLength={80}
                      required
                    />
                  </label>
                )}
                <label>
                  Электронная почта
                  <input
                    type="email"
                    name="email"
                    autoComplete="email"
                    maxLength={254}
                    required
                  />
                </label>
                <label>
                  Пароль
                  <input
                    type="password"
                    name="password"
                    autoComplete={
                      register ? "new-password" : "current-password"
                    }
                    minLength={register ? 12 : 1}
                    maxLength={256}
                    required
                  />
                </label>
                {register && (
                  <>
                    <small>От 12 символов</small>
                    <label>
                      Повторите пароль
                      <input
                        type="password"
                        name="confirm"
                        autoComplete="new-password"
                        required
                      />
                    </label>
                    <small>
                      Имя будет видно другим участникам при выборе соавторов.
                    </small>
                  </>
                )}
                <p role="alert">{error || login.error?.message}</p>
                <button disabled={login.isPending}>
                  {login.isPending
                    ? "Подождите…"
                    : register
                      ? "Зарегистрироваться"
                      : "Войти"}
                </button>
              </form>
              <button
                className="authLink"
                onClick={() => switchMode(register ? "login" : "register")}
              >
                {register ? "Уже есть аккаунт? Войти" : "Создать аккаунт"}
              </button>
              {config.data?.demo && (
                <button className="ghost" onClick={() => switchMode("demo")}>
                  Демопрофили
                </button>
              )}
            </article>
          </div>
        ) : (
          <>
            <button className="ghost" onClick={() => switchMode("login")}>
              Ко входу
            </button>
            <h1>Демопрофили</h1>
            <div className="grid">
              {names.slice(1, 10).map((name, i) => (
                <button
                  className="profile"
                  key={name}
                  disabled={login.isPending}
                  onClick={() =>
                    login.mutate({ path: "demo", data: { userId: uid(i + 1) } })
                  }
                >
                  <i aria-hidden="true">{name[0]}</i>
                  <b>{name}</b>
                  {
                    [
                      "Спикер",
                      "Спикер",
                      "Рецензент",
                      "Рецензент",
                      "Рецензент",
                      "Председатель ПК",
                      "Спикер и рецензент",
                      "Председатель · Москва",
                      "Управление стендом",
                    ][i]
                  }
                </button>
              ))}
            </div>
            <p role="alert">{login.error?.message}</p>
          </>
        )}
      </main>
    </>
  );
}
function Desk() {
  const user = useQuery({
    queryKey: ["me"],
    queryFn: () => api<User>("auth/me?compact=true"),
    refetchInterval: 60000,
  });
  const logout = useMutation({
    mutationFn: () => api("auth/logout", {}),
    onSuccess: () => loginAs(""),
  });
  if (user.data && !user.data.email) setDirectory(user.data);
  return (
    <>
      <header>
        <Link to="/">Трибуна</Link>
        <span>{user.data && (user.data.name ?? nameOf(user.data.id))}</span>
        <button disabled={logout.isPending} onClick={() => logout.mutate()}>
          Выйти
        </button>
      </header>
      <main>
        {logout.error && <p role="alert">{logout.error.message}</p>}
        {user.error && (
          <p role="alert">
            {user.error?.message}{" "}
            <button onClick={() => client.invalidateQueries()}>
              Повторить
            </button>
          </p>
        )}
        {user.data ? (
          <Platform user={user.data}>
            <Talks user={user.data} />
          </Platform>
        ) : user.isPending ? (
          "Загрузка…"
        ) : null}
      </main>
    </>
  );
}

function Talks({ user }: { user: User }) {
  const editions = useQuery({
    queryKey: ["editions"],
    queryFn: async () => {
      const data = await api<List<Edition>>("catalog/editions?size=100");
      sessionStorage.catalog = JSON.stringify(data);
      return data;
    },
    initialData: () =>
      sessionStorage.catalog
        ? (JSON.parse(sessionStorage.catalog) as List<Edition>)
        : undefined,
    refetchInterval: 10000,
  });
  const ed =
    editions.data?.items.find((e) => e.id === sessionStorage.edition) ??
    editions.data?.items[0];
  const rights =
    user.rights.filter((r) => r.edition === ed?.id).map((r) => r.authority) ??
    [];
  const role = rights.find((r) => r === sessionStorage.role) ?? rights[0];
  return (
    <>
      {editions.error && (
        <p role="alert">
          {editions.error.message}{" "}
          <button onClick={() => editions.refetch()}>Повторить</button>
        </p>
      )}
      {ed && role ? (
        <>
          <nav>
            <select
              aria-label="Выпуск"
              value={ed.id}
              onChange={(e) => {
                sessionStorage.edition = e.target.value;
                location.assign("/");
              }}
            >
              {editions.data?.items.map((e) => (
                <option key={e.id} value={e.id}>
                  {e.name}
                </option>
              ))}
            </select>
            <select
              aria-label="Роль"
              value={role}
              onChange={(e) => {
                sessionStorage.role = e.target.value;
                location.assign("/");
              }}
            >
              {rights.map((r) => (
                <option key={r} value={r}>
                  {roles[r]}
                </option>
              ))}
            </select>
            <span>
              Приём до{" "}
              {new Date(ed.deadline).toLocaleString("ru", {
                timeZone: ed.zone,
              })}{" "}
              · {ed.zone}
            </span>
          </nav>
          <Workspace user={user} ed={ed} role={role} />
        </>
      ) : editions.isPending ? (
        "Загрузка…"
      ) : null}
    </>
  );
}
createRoot(document.getElementById("root")!).render(
  <QueryClientProvider client={client}>
    <BrowserRouter>{sessionStorage.token ? <Desk /> : <Login />}</BrowserRouter>
  </QueryClientProvider>,
);
