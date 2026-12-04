# Blog REST API

A Spring Boot 3.3.4 API for organizing blog posts into categories and discussing them in comments. Anyone can read the blog. Signed-in users can write comments, and administrators can manage posts and categories. The application uses Spring MVC, Spring Security, Spring Data JPA with Hibernate, and MySQL.

## Run locally

You need a JDK that supports Java 17 and a running MySQL server. The repository includes the Maven wrapper (`./mvnw` on macOS/Linux or `mvnw.cmd` on Windows).

1. Create a development database and give your local database account permission to create tables and read and write data in it.

   ```sql
   CREATE DATABASE blog_app;
   ```

2. From the repository root, set the connection details and start the application. Replace the username and password with your local credentials. Hibernate uses `ddl-auto=update` by default so local data persists across restarts.

   ```sh
   export SPRING_DATASOURCE_URL='jdbc:mysql://localhost:3306/blog_app'
   export SPRING_DATASOURCE_USERNAME='your_mysql_user'
   export SPRING_DATASOURCE_PASSWORD='your_mysql_password'
   export APP_JWTSECRET="$(openssl rand -base64 32)"
   ./mvnw spring-boot:run -Dspring-boot.run.arguments=--springdoc.api-docs.path=/api-docs
   ```

   The application reads a Base64-encoded JWT signing key from `app.jwt-secret`. Keep the generated value across restarts if existing tokens should remain valid. The configured token lifetime is seven days.

On startup the application creates any missing `ROLE_USER` and `ROLE_ADMIN` rows. Role names are unique, so subsequent starts keep the same role IDs and account assignments. If you manage schema changes outside Hibernate, add a unique index on `role.name` before upgrading.

Check the running API with a public request. The first page of a new database has an empty `content` array.

```sh
curl 'http://localhost:8080/api/posts?pageNo=0&pageSize=5'
```

## Authentication

Register a local account, then sign in with its username or email.

```sh
curl -X POST http://localhost:8080/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"username":"reader","email":"reader@example.com","password":"local-example-password"}'

curl -X POST http://localhost:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"usernameOrEmail":"reader","password":"local-example-password"}'
```

Registration returns HTTP 201 and assigns `ROLE_USER`. Login returns an `accessToken` and a `tokenType` of `Bearer`. Send `Authorization: Bearer <accessToken>` on protected requests. The security configuration also accepts HTTP Basic authentication.

To try the admin endpoints locally, register a separate account and grant it the seeded `ROLE_ADMIN` role in the development database. Replace `local-admin` with that account’s username and run this once.

```sql
INSERT INTO user_role (user_id, role_id)
SELECT u.id, r.id FROM users u CROSS JOIN `role` r
WHERE u.username = 'local-admin' AND r.name = 'ROLE_ADMIN';
```

## Endpoints

All paths below are relative to `http://localhost:8080/api`.

| Method | Path | Access |
| --- | --- | --- |
| POST | `/auth/register`, `/auth/signup` | Public |
| POST | `/auth/login`, `/auth/signin` | Public |
| GET | `/categories`, `/categories/{categoryId}` | Public |
| POST | `/categories` | Admin |
| PUT, DELETE | `/categories/{categoryId}` | Admin |
| GET | `/posts`, `/posts/{id}`, `/posts/category/{categoryId}` | Public |
| POST | `/posts` | Admin |
| PUT, DELETE | `/posts/{id}` | Admin |
| GET | `/posts/{postId}/comments`, `/posts/{postId}/comments/{commentId}` | Public |
| POST | `/posts/{postId}/comments` | Signed-in user |
| PUT, DELETE | `/posts/{postId}/comments/{commentId}` | Comment author or admin |

Create a category with `name` and `description` first. Use its returned `id` as the `categoryId` when creating a post. A post also takes a unique `title` (at least 2 characters), a `description` (at least 10 characters), and nonempty `content`. Comments take `name`, `email`, and `message` (at least 5 characters).

Create comments through `POST /posts/{postId}/comments`. The API records the signed-in account as the author. The submitted name and email are display fields and can be reused across comments, including on the same post. Regular users receive HTTP 403 when they try to edit or delete another account’s comment. Comments created before ownership was recorded remain publicly readable, and only admins can edit or delete them.

For an existing, manually managed schema, add a nullable `BIGINT` column named `author_id` to `comment` with a foreign key to `users.id`. The local Hibernate `update` setting creates this column automatically.

If you are upgrading an existing MySQL database, Hibernate’s `update` mode can leave the old unique index on `(name, email)` in place. Run the following from the repository root with your database name and a user with `ALTER` privileges. The migration preserves existing comments and can be run again.

```sh
mysql -u your_mysql_user -p blog_app < scripts/mysql/allow-repeat-comments.sql
```

`GET /posts` uses zero-based pagination and defaults to `pageNo=0&pageSize=5&sortBy=id&sortDir=asc`. Its JSON response contains `content`, `pageNo`, `pageSize`, `totalElement`, `totalPage`, and `last`. The category-specific post endpoint returns an array. Deleting a category also deletes its posts, and deleting a post deletes its comments.

## API documentation and data model

The local launch command sets the OpenAPI path to match the public route in the security configuration. Open [Swagger UI](http://localhost:8080/swagger-ui/index.html) or fetch the [OpenAPI JSON](http://localhost:8080/api-docs). With the default Springdoc path, the schema at `/v3/api-docs` requires authentication.

![Blog database entity relationships](images/ER-diagram.png)

Swagger screenshots cover [posts and comments](images/comment_post_resource.png), [categories and authentication](images/category_authentication_resource.png), and [request and response schemas](images/schemas.png).

## Tests

Run the Mockito service tests and MockMvc controller tests without MySQL.

```sh
./mvnw -Dtest=PostServiceTests,PostControllerTests test
```

The full suite adds JPA repository tests and Spring Boot integration tests for registration, posts, and comment ownership. Create a **disposable MySQL database** called `blog_app_test` and grant the configured database account access to it. Run the following with the credentials from the local setup. This command recreates the test tables, and the post integration test deletes all posts before each test case. The database replacement override points the JPA tests at this database because the project has no embedded test driver.

```sh
SPRING_DATASOURCE_URL='jdbc:mysql://localhost:3306/blog_app_test' \
SPRING_JPA_HIBERNATE_DDL_AUTO=create \
SPRING_TEST_DATABASE_REPLACE=none \
./mvnw test
```
