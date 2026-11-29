# Лабораторная работа № 8. Сборка и развёртывание SplitGuard в Jenkins

**Задание:** развернуть приложение в Docker или Kubernetes и настроить CI/CD в Jenkins. Формат демонстрации — видеозапись.

## Как устроен стенд

Для SplitGuard выбран [Docker Compose](../../docker-compose.yml). В проекте `splitguard-demo` работают три сервиса: `frontend` (Nginx раздаёт интерфейс и передаёт запросы `/api/` в backend), `backend` (Spring Boot) и `db` (PostgreSQL). Данные хранятся в именованном томе `splitguard-demo_pg_data` и сохраняются при обновлении контейнеров приложения.

Jenkins запущен отдельно. Контроллер хранит настройки и историю сборок, а команды Git и Docker выполняет агент `docker-agent`. Для чтения ветки `main` агент использует ключ GitHub с правом только на чтение. Параметры подключения приложения к БД передаются через Jenkins Credentials.

## Проверка развёртывания

Задача `SplitGuard-infra-check` была запущена вручную. Далее Jenkins выполнил все операции на агенте:

| Этап | Наблюдаемый результат |
|---|---|
| Получение исходного кода | Агент получил из `main` коммит `e4ce8dd`. |
| Сборка и обновление | Docker Compose собрал образы backend и frontend и пересоздал их контейнеры. Контейнер PostgreSQL продолжил работу с прежним томом. |
| Проверка готовности | Все три сервиса перешли в состояние `healthy`. HTTP-запрос к `/api/auth/csrf` через Nginx прошёл успешно. |

**Результат:** сборка `SplitGuard-infra-check #1` завершилась со статусом `SUCCESS`. После развёртывания интерфейс на `http://localhost:5180/` и API через тот же адрес вернули `HTTP 200`.

**Материалы:** [инструкция по запуску стенда](../../deploy/README.md).

**Видео работы:** [google drive](https://drive.google.com/file/d/1dKQ_E5QRarHX9t3B8Y5FPTSQ2oLTqi9J/view?usp=drive_link) | [яндекс диск](https://disk.yandex.ru/i/JpceNFwd-Z_zwA)
