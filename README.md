# Job Seeker Agent

A private web app that runs on your own computer. It reads your resume, finds matching Java, Spring Boot and backend jobs in India, scores them, prepares applications and tracks them. **It never submits an application.** You approve each one, apply on the employer's page, and record the confirmation.

**New here? Follow the [user guide](docs/USER-GUIDE.md).** It covers installing, your first search and applying, step by step.

## Start it

You need Java 21 and Maven.

```powershell
mvn package -DskipTests
```

```powershell
java -jar target/job-seeker-agent.jar
```

1. Open http://127.0.0.1:8080. The user name is `agent`. The password is created on the first start and saved in `data/ui-password.txt`.
2. Upload your resume (PDF, DOCX or TXT). The original file is never changed.
3. Optional: upload a list of companies to search first.
4. Press **Search now**. A full search takes a few minutes. Then read the report.

After that it searches every day at 08:00 India time, as long as the app is running.

## Turn AI on

The app works without AI, but with less. Matching then uses fixed rules, and these are unavailable: company research and tiers, finding new employers on the web, and tailored resumes.

Open **Settings**, go to **AI**, tick **Use AI**, choose a model, paste your API key and press **Save AI settings**. **Test connection** checks the key. Changes apply at once, without a restart.

You choose the provider: Claude (the default) or OpenAI. Only the one you choose is used. Saved keys are kept unencrypted in the app's database, and the page shows only their last four characters.

You can also set AI up outside the app, as described below. The page wins over these settings once you have saved it, except that a key in an environment variable is always used first.

### Claude

```powershell
ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
```

With `ant auth login`, also set `AGENT_AI_MODE=on`. With `ANTHROPIC_API_KEY`, it turns on by itself. Usage is billed to your Claude Console account.

The model is Claude Opus 5.6, which requires 30-day data retention on your Claude account. If its safety checks decline a request, the API retries it on another Claude model (the `fallbacks` setting).

### OpenAI

Set `AGENT_AI_PROVIDER=openai` and `OPENAI_API_KEY`. Usage is billed to your OpenAI API account, separately from a ChatGPT subscription, and web searches cost extra. See [OpenAI's prices](https://developers.openai.com/api/docs/pricing).

The model is `gpt-6.2-sol`. For OpenAI's strongest and more expensive model, set `AGENT_AI_MODEL=gpt-6.3-astra`. The app asks OpenAI not to store its responses, but OpenAI may still keep [abuse monitoring logs](https://developers.openai.com/api/docs/guides/your-data) for up to 30 days.

### Token limit

Each search stops using AI at 2,000,000 tokens. Change **Most tokens per search** in Settings to raise or lower that.

## Your settings

Enter your cities, salary, notice period and work authorization on the **Settings** page. The app comes with none of these. While they are blank, it does not guess: they are left out of the scores, and prepared applications list them as questions for you.

The same values can be set under `preferences` in `config/agent.yml`. They count until you first save the Settings page. After that, only the page counts.

| Environment variable | Purpose |
|---|---|
| `AGENT_AI_PROVIDER` | `claude` or `openai` |
| `AGENT_AI_MODE` | `auto`, `on` or `off` |
| `AGENT_AI_MODEL` | Another model of the same provider. Leave it empty for the default |
| `AGENT_UI_PASSWORD` | Choose your own password |
| `AGENT_DATA_DIR` | Where data is kept. Use an absolute path, or one that starts with `./` |
| `SERVER_PORT` | Default 8080 |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Use PostgreSQL instead of the built-in database |

### Docker with PostgreSQL

Copy `.env.example` to `.env`, set the two passwords, then run:

```powershell
docker compose up -d --build
```

Then turn AI on in **Settings**, or set the keys in `.env`. Docker can't use an `ant` sign-in.

## Where jobs come from

| Source | How |
|---|---|
| Employers on Greenhouse, Lever, Ashby or SmartRecruiters | Read automatically from the public job feeds. 35 employers are included, and you can add more |
| LinkedIn, Naukri and Indeed | Not read, because they restrict automated access. You import the job alert emails they send to your own account (`.eml`), or a job list (`.json`) |
| Any portal | The app gives you search links, and you paste in a job you like |
| Other company career pages | Listed as not searched, with a link |

Every report says what was searched, what failed and what was not covered. Lever and Ashby don't publish the employer's name, so those feeds are matched by name and marked for you to check.

### Job list format

A `.json` list of up to 200 jobs. `title`, `company` and `url` are required. A description under 300 characters counts as missing.

```json
[{"title": "Java Developer", "company": "Example Ltd", "location": "Pune", "url": "https://example.com/jobs/1", "salary": "", "description": "The full text"}]
```

## How scoring works

- Scores are calculated in code, not by the AI. The AI only supplies evidence, and its quotes are checked against the resume and the job description.
- A job without a description gets no score, and no application can be prepared for it.
- Something unknown, such as salary, is left out of the score and disclosed. The coverage percentage shows how much of the score rests on known facts.
- A company rating needs a source page. Without one it stays "Unknown".
- A tailored resume can only use what is in your own resume.

## Safeguards

- Approval covers the exact package you saw. Any edit cancels it.
- "Applied" needs both your approval and a confirmation that you type in.
- The same job can't be applied to twice.
- Every status change is kept in a history.
- The app listens only on this computer and requires a password.

## Your data

Everything is stored in `data/`, which git ignores. It holds your resume and salary details, so protect that folder.

With AI on, your resume text and the job descriptions go to the provider you chose, Claude or OpenAI. Your email address and phone number are removed first; your name is not. Job sites receive only requests for their public listings.

## Develop

```powershell
mvn verify
```

The tests use a made-up resume and local stand-ins for the job feeds, the Claude API and the OpenAI API, so they need no key and cost nothing.

| Package | Role |
|---|---|
| `resume` | Reads the resume; builds the profile, skills and suggested titles |
| `company` | Company list, research and tiers |
| `job` | Job feeds, alert email and job list import, cleaning, duplicates |
| `match` | Requirement analysis and scores |
| `application` | Packages, approval, tracking |
| `search` | The 19-step search and the daily schedule |
| `report` | Reports and the Excel tracker |
| `ai` | The only code that calls Claude or OpenAI |
| `web` | Pages |
