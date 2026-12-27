# Deploying Tomato Live on Railway (signup to live URL)

This guide takes you from zero to a public URL for the Spring Boot app, with Postgres and Redis.
Railway's screens change now and then, so button names may differ a little. The steps stay the same.

**What you will end up with:** three Railway services in one project.

| Service | What it is | Created by |
|---|---|---|
| `tomato-live` | the Spring Boot app (Java 21) | your GitHub repo and a Dockerfile |
| `Postgres` | the database | Railway template |
| `Redis` | cache, rider locations and queues | Railway template |

---

## Step 0. Before you start (checklist)

- [ ] A GitHub account. Your repo is `https://github.com/Ektasinha25/tomato-live`.
- [ ] A credit or debit card, for the paid plan (see Step 2).
- [ ] The app runs locally, so you know the code works.

---

## Step 1. Add a Dockerfile and push everything to GitHub

### 1a. Create a file named `Dockerfile` (no extension) in the project root

The root is the folder that contains `pom.xml`.

```dockerfile
# ---- build stage: compile the jar ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q dependency:go-offline
COPY src src
RUN ./mvnw -q package -DskipTests

# ---- run stage: small image that only runs the jar ----
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
```

### 1b. (Optional) Create a file named `.dockerignore` next to it

This keeps the build small.

```
target
.git
.claude
postman
.postman
```

### 1c. Commit and push

Your git status showed several uncommitted and untracked files, including `payment/`, `MockPaymentController.java` and the `application.properties` changes.
**If they are not pushed, Railway builds old code.** Commit all of it:

```powershell
git add -A
git status          # read the list; make sure no .env or secret file is in it
git commit -m "Add payments, Dockerfile and Railway deployment guide"
git push origin main
```

---

## Step 2. Sign up and choose a plan

1. Go to **https://railway.com** and click **Login** or **Start a New Project**.
2. Choose **Login with GitHub** and authorize Railway.
3. Railway starts you on a trial with a small one-time credit. That credit can run out before 31 Jan, and then your services stop.
4. Open **Account Settings → Billing** (or the plan banner) and move to the **Hobby plan**. It costs about $5 a month plus usage. Check the current price on the page.
5. **Set a usage limit** under Billing → Usage limits (for example $10), so a surprise bill can't happen.

---

## Step 3. Create the project and deploy the app from GitHub

1. On the dashboard, click **New Project**.
2. Choose **Deploy from GitHub repo**.
3. If your repo isn't listed, click **Configure GitHub App**. Give Railway access to the `tomato-live` repository, then come back.
4. Select **tomato-live**. Railway finds the `Dockerfile` and starts a build.

**The first deploy will crash or fail its health check, because there is no database yet. That is expected.** Continue to Step 4.

---

## Step 4. Add Postgres and Redis

Inside the same project:

1. Click **+ New** (or press `Ctrl+K`) → **Database** → **Add PostgreSQL**.
2. Click **+ New** → **Database** → **Add Redis**.

You should now see three boxes on the project canvas: your app, `Postgres` and `Redis`.
Leave the service names as `Postgres` and `Redis`. Step 5 refers to them by those names.

---

## Step 5. Set the app's environment variables

1. Click the **tomato-live** service → **Variables** tab.
2. Add each variable below. Use **New Variable**, or **Raw Editor** to paste them all at once.

### 5a. Generate a JWT secret first

Your `JwtService` decodes the secret as **Base64**, so a plain sentence will not work. In PowerShell:

```powershell
$b = New-Object byte[] 48; [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($b); [Convert]::ToBase64String($b)
```

Copy the output. It is a long string ending in `=` or letters.

### 5b. Variables to add

| Variable | Value |
|---|---|
| `PORT` | `8080` |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://${{Postgres.PGHOST}}:${{Postgres.PGPORT}}/${{Postgres.PGDATABASE}}` |
| `SPRING_DATASOURCE_USERNAME` | `${{Postgres.PGUSER}}` |
| `SPRING_DATASOURCE_PASSWORD` | `${{Postgres.PGPASSWORD}}` |
| `SPRING_DATA_REDIS_HOST` | `${{Redis.REDISHOST}}` |
| `SPRING_DATA_REDIS_PORT` | `${{Redis.REDISPORT}}` |
| `SPRING_DATA_REDIS_PASSWORD` | `${{Redis.REDISPASSWORD}}` |
| `JWT_SECRET` | the Base64 string from 5a |
| `EVAL_ENABLED` | `true` |
| `JAVA_TOOL_OPTIONS` | `-XX:MaxRAMPercentage=75` |

Notes:
- `${{Postgres.PGHOST}}` is Railway's **reference variable** syntax. Type it exactly, with the double braces. Railway fills in the real value and keeps it updated.
- **Do not set `WEBHOOK_SECRET`.** The app's default (`whsec_aiopen_r2_test`) is what the contest expects.
- `EVAL_ENABLED=true` turns on `/api/eval/actors`, which the evaluator calls. It is off by default.
- `PORT=8080` tells Railway which port the app listens on (your `server.port` is 8080).
- Spring turns `SPRING_DATASOURCE_URL` into `spring.datasource.url` by itself, so no code change is needed.
- The app creates its tables automatically on first start (`ddl-auto=update`).

3. Click **Deploy** (or the "Apply changes" banner). Railway redeploys with the new variables.

---

## Step 6. Configure the service settings

Click the **tomato-live** service → **Settings** tab:

1. **Networking → Generate Domain.** This gives you a public URL like `tomato-live-production.up.railway.app`. If it asks for a port, enter `8080`.
2. **Deploy → Healthcheck Path:** `/actuator/health`.
3. **Deploy → Restart Policy:** *On Failure* (the default is fine).
4. **Serverless / App Sleeping:** make sure it is **OFF**. Otherwise the app stops after idle time and the first request is slow.

---

## Step 7. Watch the deployment

1. Open the service → **Deployments** tab → click the latest deployment.
2. **Build Logs** should end with the Maven build finishing and the image being pushed.
3. **Deploy Logs** should show a line like `Started TomatoLiveApplication in ... seconds`.
4. When the status turns green and says **Active**, it is live.

---

## Step 8. Verify it works (the last step)

Replace `YOUR-URL` with your Railway domain.

```powershell
# 1. Health: expect {"status":"UP", ...} with db and redis UP
curl https://YOUR-URL/actuator/health

# 2. Swagger docs: open in a browser (the contest requires /docs)
start https://YOUR-URL/docs
```

Then run your **Postman collection** against `https://YOUR-URL`:
change the base URL variable in Postman from `http://localhost:8080` to your Railway URL, and run the flow.
Start with `POST /api/eval/actors`, then sign in, place an order, and so on.

**You are done when:**
- [ ] `/actuator/health` returns `UP`
- [ ] `/docs` loads
- [ ] `/api/eval/actors` returns actors (not 404)
- [ ] A sign-in and an order work through the live URL

Submit this URL as your **live deployment link**.

---

## Step 9. Keep it alive until 31 Jan

- Keep the Hobby plan active and the card valid.
- Don't delete the project or any of the three services.
- Check the dashboard now and then, and look at **Usage** to see you are inside your limit.
- To ship a fix later, just `git push origin main`. Railway redeploys automatically.

---

## Troubleshooting

| Symptom | Likely cause and fix |
|---|---|
| Build fails with `mvnw: not found` or `permission denied` | The Dockerfile's `chmod +x mvnw` line is missing, or `.mvn` / `mvnw` weren't pushed. Run `git ls-files mvnw .mvn`. |
| Build fails with `release version 21 not supported` | The Docker image isn't Java 21. Check the first `FROM` line. |
| Deploy logs: `Connection refused` or `UnknownHostException` for Postgres | `SPRING_DATASOURCE_URL` is wrong, or the service isn't named `Postgres`. Re-check the reference variables in Step 5. |
| Deploy logs: `password authentication failed` | `SPRING_DATASOURCE_PASSWORD` is missing or typed wrongly. Use the reference variable. |
| Deploy logs: `NOAUTH Authentication required` | `SPRING_DATA_REDIS_PASSWORD` is not set. |
| Deploy logs: `Illegal base64 character` or `WeakKeyException` | `JWT_SECRET` is not valid Base64, or is too short. Regenerate it with Step 5a. |
| Domain opens but shows "Application failed to respond" (502) | `PORT` doesn't match the app port. Set `PORT=8080`, and set the domain's target port to 8080. |
| Deploy killed or out-of-memory | Keep `JAVA_TOOL_OPTIONS=-XX:MaxRAMPercentage=75`. If it keeps happening, raise the service's memory limit. |
| `/api/eval/actors` returns 404 | `EVAL_ENABLED=true` isn't set on the app service, or you haven't redeployed since adding it. |
| Services stopped by themselves | The trial credit ran out. Upgrade to Hobby (Step 2). |
| Old behaviour after you changed code | You didn't push to GitHub, or you pushed a different branch. Railway deploys the branch set in Settings → Source. |

---

## Quick summary

1. Add `Dockerfile` → commit → push to GitHub.
2. Sign up on Railway with GitHub → upgrade to Hobby → set a usage limit.
3. New Project → Deploy from GitHub repo.
4. Add PostgreSQL and Redis to the same project.
5. Set variables on the app (database, Redis, `JWT_SECRET`, `EVAL_ENABLED`, `PORT`).
6. Generate a domain, set the health check path, keep sleeping OFF.
7. Check `/actuator/health`, `/docs`, `/api/eval/actors`, then run Postman against the live URL.
