# Демонстрационный стенд SplitGuard

Ветка `lab-08-compose`. Для запуска нужен Docker Desktop с Linux-контейнерами
и Docker Compose 2.20.2 или новее. Java и Node.js устанавливаются в сборочных образах.

Из корня репозитория подготовьте `.env` с четырьмя значениями из
[инструкции ЛР 6](../labs/lab-06-implementation/README.md#1-подготовить-env):
`DB_PASSWORD`, `PM_PASSWORD`, `ANALYST_PASSWORD`, `STORE_API_KEY`.
Если `.env` уже настроен, используйте его. Пароли сотрудников используются при
первом создании учётных записей в учебном профиле Spring `local`.

Запуск из Git Bash:

```bash
export COMPOSE_PROJECT_NAME=splitguard-demo DB_PORT=15438
docker compose up --build -d --wait
docker compose ps
```

Откройте [SplitGuard](http://localhost:5180). Nginx раздаёт интерфейс и
перенаправляет `/api/` в Spring Boot. Backend подключается к `db:5432`;
при старте Flyway применяет миграции. Отдельное имя проекта выделяет свой
том `splitguard-demo_pg_data`, а порт `15438` позволяет оставить локальную БД
ЛР 6 на `5432`. Во всех командах используйте то же имя проекта и порт
(при открытии новой вкладки повторите `export`).

**Сценарий проверки:**

1. Войдите как `product_manager` с паролем `PM_PASSWORD`. В реестре выберите
   **Новый эксперимент**, укажите название и уникальный ключ и сохраните черновик.
2. В терминале пересоздайте контейнеры приложения:
   `docker compose up -d --wait --force-recreate --no-deps backend frontend`.
3. Обновите страницу, снова войдите и откройте тот же эксперимент из реестра.
   Название, ключ и статус **Черновик** должны сохраниться.

Остановка с сохранением данных: `docker compose down`.
