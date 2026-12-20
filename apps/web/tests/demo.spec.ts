import { test, expect } from "@playwright/test";
test("T12 · от черновика до освобождения слота", async ({ page }) => {
  const errors: string[] = [];
  page.on("pageerror", (e) => errors.push(e.message));
  page.on("dialog", (d) => d.accept());
  const button = (name: string) =>
    page.getByRole("button", { name, exact: true });
  const click = async (name: string) => button(name).click();
  const visible = async (text: string) =>
    expect(page.getByText(text, { exact: false }).first()).toBeVisible();
  const title = "Порядок событий в очереди";
  async function login(name: string) {
    if (await button("Выйти").isVisible()) await click("Выйти");
    await page.getByRole("button", { name: "Демопрофили" }).click();
    await page.locator(".profile").filter({ hasText: name }).click();
    await expect(button("Выйти")).toBeVisible();
    await expect(page.locator("header span")).toHaveText(name);
    await expect(page.getByText("Обоснование", { exact: true })).toHaveCount(0);
  }
  async function open(name: string) {
    await login(name);
    await page.getByRole("link").filter({ hasText: title }).click();
    await expect(
      page.getByRole("heading", { name: title, level: 1 }),
    ).toBeVisible();
  }
  async function width() {
    expect(
      await page.evaluate(
        () => document.documentElement.scrollWidth <= innerWidth,
      ),
    ).toBeTruthy();
  }
  await page.goto("/");
  await page.setViewportSize({ width: 375, height: 812 });
  await width();
  await login("Анна");
  await click("Создать заявку");
  await click("Подать заявку");
  await visible("Проверьте поля");
  await page.getByLabel("Название").fill(title);
  await click("Сохранить черновик");
  await visible("Сохранено");
  await page.reload();
  await expect(page.getByLabel("Название")).toHaveValue(title);
  await page.getByLabel("Тезисы").fill("Разбор отказов в боевой системе");
  await page.getByLabel("Целевая аудитория").fill("Разработчики");
  await page.getByLabel("Формат").selectOption("TALK");
  await page.getByLabel("Длительность").selectOption("30");
  await width();
  await click("Подать заявку");
  await visible("На рассмотрении");
  await page.setViewportSize({ width: 1440, height: 900 });
  await open("Мария");
  await click("Назначить · Ирина");
  await visible("Ирина · Активно");
  await click("Назначить · Олег");
  await visible("Олег · Активно");
  await open("Ирина");
  await page.getByText("Конфликт интересов или самоотвод").click();
  await page.getByLabel("Причина").fill("Один проект");
  await click("Заявить конфликт");
  await visible("Оценивание закрыто");
  await open("Мария");
  await click("Ознакомлен с конфликтом · Ирина");
  await expect(button("Ознакомлен с конфликтом · Ирина")).toHaveCount(0);
  await click("Назначить · Павел");
  await visible("Павел · Активно");
  for (const name of ["Олег", "Павел"]) {
    await open(name);
    await page.getByLabel("Обоснование").fill("Подробный разбор " + name);
    await click("Отправить оценку");
    await visible("Подробный разбор " + name);
    await open("Мария");
    if (name === "Олег") {
      await visible("1/2");
      await expect(button("Зафиксировать решение")).toBeDisabled();
    }
  }
  await visible("2/2");
  await login("Оператор");
  await click("Отключить почту");
  await expect(button("Включить почту")).toBeVisible();
  await open("Мария");
  await page.getByLabel("Публичный комментарий").fill("Ждём на конференции");
  await click("Зафиксировать решение");
  await visible("Решение зафиксировано");
  await login("Оператор");
  await visible("Слоты программы · 0");
  await open("Анна");
  await visible("Ждём на конференции");
  await expect(page.getByText("Подробный разбор Павел")).toHaveCount(0);
  await click("Подтвердить участие");
  await visible("Участие подтверждено");
  await login("Оператор");
  await visible("Слоты программы · 1");
  await visible(title);
  await open("Анна");
  await click("Отказаться");
  await visible("Отказ от участия");
  await login("Оператор");
  await visible("Слоты программы · 0");
  await click("Включить почту");
  await visible("Решение ПК · Анна · Доставлено");
  await width();
  expect(errors).toEqual([]);
});
test("Поздняя правка, вопрос, ответ и отзыв", async ({ page }) => {
  const click = async (name: string) =>
    page.getByRole("button", { name, exact: true }).click();
  async function open(profile: string, title: string, edition = false) {
    if (await page.getByRole("button", { name: "Выйти" }).isVisible())
      await click("Выйти");
    await page.getByRole("button", { name: "Демопрофили" }).click();
    await page.locator(".profile").filter({ hasText: profile }).click();
    if (edition)
      await page
        .getByLabel("Выпуск")
        .selectOption({ label: "Столица • Архитектура" });
    await page.getByRole("link").filter({ hasText: title }).click();
  }
  await page.goto("/");
  await open("Борис", "Как измерять задержки", true);
  await page.getByLabel("Название").fill("Гистограммы задержек");
  await page.getByLabel("Причина поздней правки").fill("Уточнение темы");
  await click("Запросить правку");
  await expect(page.getByText("Ожидает согласования")).toBeVisible();
  await open("Елена", "Как измерять задержки");
  await click("Одобрить правку");
  await expect(page.locator("h1")).toHaveText("Гистограммы задержек");
  await page.getByLabel("Задать вопрос").fill("Будут ли примеры?");
  await click("Задать вопрос");
  await expect(page.getByText("Будут ли примеры?")).toBeVisible();
  await open("Борис", "Гистограммы задержек", true);
  await page.getByLabel("Ответить").fill("Будут");
  await click("Ответить");
  await expect(page.getByText("Будут", { exact: true })).toBeVisible();
  page.on("dialog", (d) => d.accept());
  await click("Отозвать");
  await expect(page.getByText("Отозвана · Версия 2")).toBeVisible();
});
test("Регистрация, заявка, выход и вход по паролю", async ({ page }) => {
  const email = "speaker" + Date.now() + "@example.org";
  const password = "Test-form-23904";
  const click = async (name: string) =>
    page.getByRole("button", { name, exact: true }).click();
  await page.goto("/");
  await click("Создать аккаунт");
  await page.getByLabel("Имя и фамилия").fill("Дарья Волкова");
  await page.getByLabel("Электронная почта").fill(email);
  await page.getByLabel("Пароль", { exact: true }).fill(password);
  await page.getByLabel("Повторите пароль").fill(password);
  await click("Зарегистрироваться");
  await expect(page.locator("header span")).toHaveText("Дарья Волкова");
  await click("Доклады");
  await click("Создать заявку");
  await page.getByLabel("Название").fill("Свой аккаунт");
  await click("Сохранить черновик");
  await expect(page.getByText("Сохранено")).toBeVisible();
  await click("Выйти");
  await page.getByLabel("Электронная почта").fill(email);
  await page.getByLabel("Пароль", { exact: true }).fill(password);
  await click("Войти");
  await click("Доклады");
  await expect(page.getByText("Свой аккаунт")).toBeVisible();
});
test("Конференция, билет, отметка входа и смена пароля", async ({ page }) => {
  const email = "organizer" + Date.now() + "@example.org";
  const password = "Local-demo-2026!";
  const click = async (name: string) =>
    page.getByRole("button", { name, exact: true }).click();
  const fill = async (label: string, value: string) =>
    page.getByLabel(label, { exact: true }).fill(value);
  await page.goto("/");
  await page.setViewportSize({ width: 375, height: 812 });
  await click("Создать аккаунт");
  await fill("Имя и фамилия", "Антон Орлов");
  await fill("Электронная почта", email);
  await fill("Пароль", password);
  await fill("Повторите пароль", password);
  await click("Зарегистрироваться");
  await click("Организатор");
  await page.getByText("Создать конференцию", { exact: true }).click();
  await fill("Название конференции", "Проверка программы");
  await fill("Описание", "Архитектура");
  await fill("Место или онлайн-площадка", "Москва");
  await fill(
    "Срок подачи",
    new Date(Date.now() + 172800000).toISOString().slice(0, 16),
  );
  await fill(
    "Начало конференции",
    new Date(Date.now() + 864000000).toISOString().slice(0, 16),
  );
  await click("Опубликовать конференцию");
  await expect(
    page.locator("summary").filter({ hasText: "Проверка программы" }),
  ).toBeVisible();
  await click("Конференции");
  await page
    .locator("article")
    .filter({ hasText: "Проверка программы" })
    .getByRole("button", { name: "Получить билет" })
    .click();
  await expect(page.getByText(/Билет выдан/)).toBeVisible();
  await click("Организатор");
  await page
    .locator("summary")
    .filter({ hasText: "Проверка программы" })
    .click();
  await click("Отметить вход");
  await expect(page.getByText(/Вход отмечен/)).toBeVisible();
  await click("Аккаунт");
  await fill("Имя и фамилия", "Антон О.");
  await fill("Текущий пароль", password);
  await fill("Новый пароль · необязательно", password + "X");
  await click("Сохранить профиль");
  await expect(page.locator("header span")).toHaveText("Антон О.");
  await click("Выйти");
  await fill("Электронная почта", email);
  await fill("Пароль", password);
  await click("Войти");
  await expect(page.getByText("Неверная почта или пароль")).toBeVisible();
  await fill("Пароль", password + "X");
  await click("Войти");
  await click("Мои билеты");
  await expect(page.getByText(/Вход отмечен/)).toBeVisible();
  expect(
    await page.evaluate(
      () => document.documentElement.scrollWidth <= innerWidth,
    ),
  ).toBeTruthy();
});
