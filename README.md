# Фитнес-клуб

- **Тема:** Фитнес-клуб
- **Номер варианта:** 8
- **Студент:** Загвоздин Денис Сергеевич
- **Группа:** РИМ-250950
- **Схема таблиц:** [V1__create_fitness_club_schema.sql](./src/main/resources/db/migration/V1__create_fitness_club_schema.sql)

## Запуск

1. `docker compose up -d`
2. `./mvnw spring-boot:run`
3. Демоданные `./mvnw spring-boot:run -Dspring-boot.run.profiles=demo`

## Самопроверка

| Пункт | Класс / метод | Результат |
|---|---|---|
| 1. Redis | `RedisConfig.cacheManager` | На `PING` Redis отвечает `PONG` |
| 2. Кэш | `FitnessClubService.findTrainers`, `registerTrainer` | В логе есть SELECT при первом GET и после POST. Второй GET читает кэш. TTL 60 с |
| 3. Лимит | `BookingRateLimiter.retryAfterSeconds`, `RedisDemoController.book` | HTTP 201, 201, 201, 429. Счётчик 3, TTL до 60 с |
| 4. Рейтинг | `SessionRankingService.top`, `position`, `rebuild` | У йоги 2 записи, место 1 в REST и 0 в Redis. После удаления ключа и перезапуска рейтинг восстановлен |
| 5. Демонстрация | `DemoRunner.run`, `RedisDemoController` | [Запросы для Goland](queries.http) |

<details>
<summary>Проверка через curl и redis-cli</summary>

```sh
api=http://127.0.0.1:8080/api
redis_cli() { docker compose exec -T redis redis-cli --raw "$@"; }
redis_cli PING

curl -s "$api/trainers"
curl -s "$api/trainers"
redis_cli GET trainers::all
redis_cli TTL trainers::all
curl -s "$api/trainers" --json '{"firstName":"Иван","lastName":"Крылов"}'
curl -s "$api/trainers"

for id in 3 4 5 6; do
  curl -i "$api/sessions/$id/bookings" --json '{"clientId":1}'
done
redis_cli GET rate_limit:bookings:client:1
redis_cli TTL rate_limit:bookings:client:1

curl -s "$api/rankings/sessions?limit=5"
curl -s "$api/rankings/sessions/1"
redis_cli ZREVRANGE ranking:sessions 0 4 WITHSCORES
redis_cli ZREVRANK ranking:sessions 1
```
</details>
