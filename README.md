# Job Seeker Agent

A private web app that runs on your own computer. It reads your resume, finds jobs in India that suit it, scores them, prepares applications and tracks them. **It never submits an application.** You approve each one, apply on the employer's page, and record the confirmation.

**New here? Follow the [user guide](docs/USER-GUIDE.md).** It covers installing, your first search and applying, step by step. See the [roadmap](docs/ROADMAP.md) for what may come next.

## What it does

- **Finds jobs** on 35 employers' public job feeds, searches every day, and imports your LinkedIn, Naukri and Indeed job alert emails.
- **Searches Adzuna**, which lists jobs of every profession, with your own free key.
- **Follows your resume.** It looks for the job titles your resume supports. Software roles work without AI. Any other profession needs AI on. You can change the titles.
- **Scores each job** against your resume, and shows the skills you have and lack.
- **Prepares applications** for the best matches: resume, cover letter and form answers.
- **Tracks them** from approval to interview, with follow-up dates and an Excel download.
- **With AI on**, also researches companies, finds more employers and tailors your resume. You choose Claude or OpenAI with your own paid key, or a [free model on your computer](#free-option-a-model-on-your-computer) through Ollama, which cannot search the web.

## Start it

You need Java 21 and Maven. To use Docker instead, see [Docker image](#docker-image) or [Docker with PostgreSQL](#docker-with-postgresql).

```powershell
mvn package -DskipTests
```

```powershell
java -jar target/job-seeker-agent.jar
```

1. Open http://127.0.0.1:8080. Sign in with the user name `agent` and the password `jobseeker`.
2. Upload your resume (PDF, DOC, DOCX or TXT). The original file is never changed.
3. Open **Settings** and enter your cities, salary, notice period and work authorization.
4. Optional: [turn AI on](#turn-ai-on), add your Adzuna ID and key under **Job search service**, or upload a list of companies to search first. For work outside software, AI and Adzuna are both needed in practice.
5. Press **Search now** on **Home**. A full search takes a few minutes. Then read the report.

After that it searches every day at 08:00 India time, as long as the app is running.

To update, stop the app with Ctrl+C, get the new version, and run the two commands again. Your data stays.

## Use the Jobs page

The page has three lists:

- **Found by search:** what the app collected itself. Jobs still waiting for a score are under **Not scored yet**, with their posting date.
- **From your job alert emails:** jobs you uploaded with **Upload job alert emails**.
- **Added by you:** jobs you entered with **Paste one job from any website**.

**Add a job** at the top takes you to both of those buttons, and the round **i** beside their save buttons explains each one. To filter, set the boxes and press **Show matching jobs**. **Search**, **Tier** and **Posted within** (24 hours to 30 days) apply to all three lists, but not to **Not scored yet**. **Minimum match** applies only to **Found by search**. **Posted within** hides jobs that have no posting date, so choose **Any time** to see them.

## Turn AI on

The app works without AI, but with less. Matching then uses fixed rules, and these are unavailable: company research and tiers, finding new employers on the web, and tailored resumes.

For work outside software, AI is needed: it works out the profession, the job titles and what each job asks for.

The steps below are for Claude and OpenAI. For no cost and no key, use the [free option](#free-option-a-model-on-your-computer).

1. Create an API key in the [Claude Console](https://platform.claude.com/settings/keys) or on the [OpenAI Platform](https://platform.openai.com/api-keys). Both bill you for use, separately from a claude.ai or ChatGPT subscription.
2. In **Settings**, under **AI**, tick **Use AI**, choose a model and paste the key.
3. Press **Save AI settings**, then **Test connection**.
4. If you uploaded your resume before this, upload it again so the AI reads it too.

Changes apply at once, without a restart. **Most tokens per search** caps the use of each search, and starts at 2,000,000. When a search reaches it, the remaining AI steps are skipped and reported.

| Provider | Models | Good to know |
|---|---|---|
| Claude (default) | Claude Opus 5.6 (recommended), Claude Sonnet 5.6 | Opus 5.6 requires 30-day data retention on your Claude account. If a model's safety checks decline a request, the API retries it on another Claude model |
| OpenAI | GPT-6.2 Sol (recommended), GPT-6.3 Astra | [Web searches cost extra](https://developers.openai.com/api/docs/pricing). The app asks OpenAI not to store its responses, but OpenAI may keep [abuse monitoring logs](https://developers.openai.com/api/docs/guides/your-data) for up to 30 days |

### Free option: a model on your computer

[Ollama](https://ollama.com/download) runs AI models on your own computer. It needs no account or key, and nothing is sent out.

1. Install [Ollama](https://ollama.com/download) and leave it running.
2. Download a model, about 3.3 GB:

   ```powershell
   ollama pull qwen3.5:4b
   ```

3. Start the app, or rebuild it first if your copy is older than this option (see [Start it](#start-it)).
4. In **Settings**, under **AI**, tick **Use AI** and choose **Qwen 3.5 4B**. Leave the key boxes empty. Other models you have downloaded are offered too.
5. Press **Save AI settings**, then **Test connection**. The first answer can take a few minutes while the model loads.
6. Upload your resume again on **Home**, so the model reads it too.

What to expect compared with a paid model:

- **No web search.** It does not research companies or find new employers.
- **Slower.** Without a graphics card, one job can take several minutes, so a search reads at most 10 job descriptions with it.
- **Less accurate.** Check what it drafts. Quotes are still checked against your resume and the job description.
- Plan for at least 8 GB of memory, and preferably 16 GB.

With Docker Compose, the app finds Ollama on your computer by itself. With the single image, it does on Docker Desktop. On Linux, add `--add-host=host.docker.internal:host-gateway` to `docker run`, and make Ollama listen for the container. Set `OLLAMA_URL` if Ollama runs somewhere else; job descriptions and your resume go to that address.

### Set AI up outside the app

This suits servers and shared setups. Until you first save the AI section in Settings, these environment variables decide. After that, the page does, except that a key in an environment variable is always used before a saved one.

- **Claude:** sign in with the `ant` command line tool and set `AGENT_AI_MODE=on`, or set `ANTHROPIC_API_KEY`.

  ```powershell
  ant auth login   # or set ANTHROPIC_API_KEY, ant CLI: https://platform.claude.com/docs/en/cli-sdks-libraries/cli/quickstart
  ```

- **OpenAI:** set `AGENT_AI_PROVIDER=openai` and `OPENAI_API_KEY`.
- **Ollama:** set `AGENT_AI_PROVIDER=ollama`, and `AGENT_AI_MODEL` for a model other than `qwen3.5:4b`.

## Your settings

**Job titles** decide which jobs are collected. They come from your resume, and you can change them on the **Settings** page. A title outside software collects jobs whose title contains those words. After changing titles, press **Search now**. The next search also closes jobs that no longer match, except ones with an application.

Enter your cities, salary, notice period and work authorization on the same page. The app comes with none of these. While they are blank, it does not guess: they are left out of the scores, and prepared applications list them as questions for you.

The same values can be set under `preferences` in `config/agent.yml`. They count until you first save the Settings page. After that, only the page counts.

Saving the page scores your jobs again and updates the answers in applications that still wait for approval. Applications you already approved stay as they are.

| Environment variable | Purpose |
|---|---|
| `ANTHROPIC_API_KEY`, `OPENAI_API_KEY` | An API key, used before one saved in the app |
| `AGENT_AI_PROVIDER` | `claude` or `openai` |
| `AGENT_AI_MODE` | `auto` (on when a key is set), `on` or `off` |
| `AGENT_AI_MODEL` | Another model of the same provider. Leave it empty for the default |
| `AGENT_UI_PASSWORD` | Your own password instead of `jobseeker` |
| `AGENT_DATA_DIR` | Where data is kept. Use an absolute path, or one that starts with `./` |
| `SERVER_PORT` | Default 8080 |
| `DB_URL`, `DB_USER`, `DB_PASSWORD` | Use PostgreSQL instead of the built-in database |
| `ADZUNA_APP_ID`, `ADZUNA_APP_KEY` | Adzuna credentials, used before those saved in the app |

### Docker image

One container with the built-in database. It needs only Docker. Build it from the project folder:

```powershell
docker build -t job-seeker-agent .
```

```powershell
docker run -d --name job-seeker -p 127.0.0.1:8080:8080 -v jobseeker-data:/app/data job-seeker-agent
```

Open http://127.0.0.1:8080 and sign in as `agent` with `jobseeker`. Keep `127.0.0.1:` in the command, so that only your computer can reach the app. If port 8080 is busy, use `127.0.0.1:8085:8080` and open port 8085.

Stop it with `docker stop job-seeker` and start it again with `docker start job-seeker`. To update, build the new version, run `docker rm -f job-seeker` and run the `docker run` command again. Your data stays in the `jobseeker-data` volume.

#### Publish the image

The [publishing guide](docs/PUBLISHING.md) has every step, including what to check first.

The image holds only the built app. Your resume, keys and settings are not in it. Replace `yourname` with your Docker Hub username, and create the repository as private first if it should not be public:

```powershell
docker login
```

```powershell
docker tag job-seeker-agent yourname/job-seeker-agent:0.1.0
```

```powershell
docker push yourname/job-seeker-agent:0.1.0
```

Others run the `docker run` command above with `yourname/job-seeker-agent:0.1.0` as the image name. This builds for the kind of computer you build on. To cover both Intel or AMD computers and Apple Silicon Macs, publish with one command instead:

```powershell
docker buildx build --platform linux/amd64,linux/arm64 -t yourname/job-seeker-agent:0.1.0 --push .
```

The image is for use on each person's own computer. Don't host it as a website: it has one user and a password that everyone knows.

### Docker with PostgreSQL

Copy `.env.example` to `.env`, set `DB_PASSWORD`, then run:

```powershell
docker compose up -d --build
```

Open http://127.0.0.1:8080 and sign in as `agent` with `jobseeker`, or the `AGENT_UI_PASSWORD` you set. Turn AI on in **Settings**, or set a key in `.env`. Docker can't use an `ant` sign-in.

## Where jobs come from

| Source | How |
|---|---|
| Employers on Greenhouse, Lever, Ashby or SmartRecruiters | Read automatically from the public job feeds. 35 employers are included, and you can add more |
| Adzuna | Searched through its API, once you add your own ID and key in **Settings**. The first 6 job titles in the first 3 cities, up to 50 results each. Only the start of each description is available. Its [terms](https://developer.adzuna.com/docs/terms_of_service) allow personal job search, and ask for a commercial licence for other uses |
| LinkedIn, Naukri and Indeed | Not read, because they restrict automated access. You import the job alert emails they send to your own account (`.eml`, or the email saved as `.pdf`), or a job list (`.json`) |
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
- The overall score is 40% resume match, 30% company quality, 15% salary, 10% career growth and 5% location.
- The match score is weighted for the field your resume belongs to. Testing skills count most for a tester, for example. Outside software, professional skills count 60%, licences and qualifications 20%, and experience and leadership 20%.
- Outside software, only jobs that the AI has read get a score.
- A required licence, registration or degree that the resume does not show limits the match to 55.
- A job from Adzuna has only the start of its description, so its match is rough and at most 75, and no application can be prepared until you paste in the full text.
- A job without any description gets no score, and no application can be prepared for it.
- Something unknown, such as salary, is left out of the score and disclosed. The coverage percentage shows how much of the score rests on known facts.
- Older postings move down the lists after 30, 90 and 180 days, but their scores stay the same. Jobs posted more than 180 days ago are marked **Old posting**.
- A company rating needs a source page. Without one it stays "Unknown".
- A tailored resume can only use what is in your own resume.

## Safeguards

- Approval covers the exact package you saw. Any edit cancels it.
- "Applied" needs both your approval and a confirmation that you type in.
- The same job can't be applied to twice.
- Every status change is kept in a history.
- The app listens only on this computer and requires a password. The standard one, `jobseeker`, is the same for everyone, so never make the app reachable by others with it. With `docker run`, publish the port as `-p 127.0.0.1:8080:8080`.

## Your data

Everything is stored in `data/`, which git ignores. With Docker, it is in Docker volumes instead: `jobseeker-data` for the single image, and two volumes with Docker Compose. `docker volume rm jobseeker-data` or `docker compose down -v` deletes it for good.

It holds your resume, salary details and any keys you saved. Keys are not encrypted, and the pages show only their last four characters. Protect these files, and remove the keys in **Settings** before you pass the computer on.

With Claude or OpenAI, your resume text and the job descriptions go to that provider. Your email address and phone number are removed first; your name is not. With Ollama they stay on your computer, unless you point `OLLAMA_URL` elsewhere. Adzuna receives your job titles and cities. Other job sites receive only requests for their public listings.

## Develop

```powershell
mvn verify
```

The tests use a made-up resume and local stand-ins for the job feeds, Adzuna, the Claude API, the OpenAI API and Ollama, so they need no key and cost nothing.

| Package | Role |
|---|---|
| `resume` | Reads the resume; builds the profile, skills and suggested titles |
| `company` | Company list, research and tiers |
| `job` | Job feeds, Adzuna, alert email and job list import, cleaning, duplicates |
| `match` | Requirement analysis and scores |
| `application` | Packages, approval, tracking |
| `search` | The 19-step search and the daily schedule |
| `report` | Reports and the Excel tracker |
| `config` | Settings and sign-in |
| `common` | Shared helpers |
| `ai` | AI settings, and the code that calls Claude, OpenAI or Ollama |
| `web` | Pages |

## License

[MIT](LICENSE). Anyone may use, change and share this project, as long as they keep the copyright notice. It comes with no warranty. The job sites and services it reads keep their own terms.
