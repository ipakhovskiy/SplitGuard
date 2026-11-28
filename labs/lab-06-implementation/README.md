# Лабораторная работа № 6. Реализация SplitGuard

## Локальный запуск

Понадобятся Docker Desktop с Docker Compose, JDK 25 и Node.js 24 с npm. Команды ниже рассчитаны на Git Bash. Каждую новую вкладку терминала открывайте в корне репозитория, рядом с `docker-compose.yml`.

### 1. Подготовить `.env`

Если в корне проекта уже есть настроенный `.env`, используйте его. При первом запуске после клонирования создайте этот файл и подставьте свои пароли:

```dotenv
DB_PASSWORD=<пароль PostgreSQL>
PM_PASSWORD=<пароль менеджера>
ANALYST_PASSWORD=<пароль аналитика>
```

### 2. Запустить PostgreSQL и backend

Запустите Docker Desktop. В первой вкладке терминала выполните:

```bash
docker compose up -d --wait db
cd backend
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

PostgreSQL будет доступен на `localhost:5432`, backend — на `localhost:8080`. При первом запуске Flyway создаст таблицы, а профиль `local` — учётные записи. Оставьте терминал открытым.

Если удобнее запускать backend из **IntelliJ IDEA**, после запуска PostgreSQL откройте `backend/pom.xml` как Maven-проект и запустите `SplitGuardApplication`. В конфигурации Run укажите рабочую директорию `backend/` и переменную окружения `SPRING_PROFILES_ACTIVE=local`. Это альтернатива команде `./mvnw spring-boot:run`.

### 3. Запустить frontend и войти

Во второй вкладке терминала выполните:

```bash
cd frontend
npm ci
npm run dev
```

`npm ci` нужен при первом запуске и после изменения `package-lock.json`. Если backend запущен на `8081` вместо `8080`, используйте `SPLITGUARD_BACKEND_URL=http://127.0.0.1:8081 npm run dev` вместо последней команды.

Откройте **[http://localhost:5173](http://localhost:5173)**. Для входа используйте логин `product_manager` и пароль `PM_PASSWORD` из `.env` либо логин `analyst` и пароль `ANALYST_PASSWORD`. После входа откроется реестр экспериментов.
