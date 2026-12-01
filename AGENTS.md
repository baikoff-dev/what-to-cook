# What to Cook

## Проект

- Backend приложения написан на Java и Spring Boot.
- Отдельный frontend находится в `frontend` и использует React, TypeScript и Vite.
- Базовый Java-пакет — `io.github.baikoff.whattocook`.
- Для Maven используется Wrapper, включённый в репозиторий.
- Основной язык интерфейса и описательной документации — русский.
- PostgreSQL запускается через Docker Compose.
- Flyway — единственный разрешённый механизм изменения схемы базы данных.
- Hibernate проверяет схему и не должен создавать или обновлять её.

## Процесс разработки

- Реализуй функции небольшими и понятными итерациями.
- Объясняй важные решения по Java, Spring и архитектуре.
- Для неоднозначной задачи сначала исследуй существующее поведение и только
  потом предлагай изменения.
- Перед реализацией согласуй один пользовательский сценарий и план изменений.
- Разрабатывай новое поведение по Outside-In TDD согласно
  `docs/testing-strategy.md`.
- До изменения рабочего кода добавь падающий acceptance-тест и покажи
  ожидаемый RED.
- Во время обучения остановись после RED, объясни причину падения и дождись
  подтверждения перед переходом к GREEN.
- Добавляй быстрые unit-тесты для нетривиальных бизнес-правил, когда они
  помогают вести реализацию.
- Не удаляй и не ослабляй тест только ради успешного прохождения набора тестов.
- Сначала запускай новый тест, затем связанные тесты и в конце полный набор.
- Обновляй документацию при изменении поведения, архитектуры, запуска или
  процесса разработки.
- Не добавляй зависимости без объяснения их назначения.
- Не создавай commit и не выполняй push без отдельного запроса.
- Не изменяй файлы, не связанные с текущей задачей.

## Команды

- Тесты в Windows: `.\mvnw.cmd test`
- Запуск в Windows: `.\mvnw.cmd spring-boot:run`
- Запуск базы: `docker compose up -d postgres`
- Состояние базы: `docker compose ps`
- Логи базы: `docker compose logs postgres`
- Остановка базы: `docker compose stop postgres`
- Проверка backend-контейнера: `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\backend-container-smoke.ps1`
- Проверка полного контейнерного стека: `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\full-stack-container-smoke.ps1`
- Проверка сохранности данных и изображений: `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\persistence-container-smoke.ps1`
- Проверка контракта GitHub Actions: `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\ci-workflow-smoke.ps1`
- Тесты в Unix: `./mvnw test`
- Запуск в Unix: `./mvnw spring-boot:run`
- Установка frontend-зависимостей в Windows: `cd frontend; npm.cmd install`
- Запуск frontend в Windows: `cd frontend; npm.cmd run dev`
- Проверки frontend в Windows: `cd frontend; npm.cmd run lint; npm.cmd run test; npm.cmd run build`
