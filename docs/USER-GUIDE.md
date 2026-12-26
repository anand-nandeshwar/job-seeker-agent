# User guide

This guide takes you from nothing to your first approved job application. You don't need to know how to program.

## What the app does

You give it your resume. It searches live listings for jobs in India that suit your resume, scores each one against your resume, and prepares applications for the best ones. **It never sends an application.** You approve it, apply on the employer's page yourself, and record that you did.

**Software work** (backend, frontend, mobile, data, testing, DevOps and so on) needs no extra setup. **For any other profession**, such as nursing, accounting, teaching, sales or mechanical engineering, do both of these before your first search: [turn on AI](#4-turn-on-ai-optional) and [add the job search service](#add-the-job-search-service).

It runs on your own computer, for one person. If two people want to use it, each needs their own copy.

## 1. Install

1. Install [Docker Desktop](https://docs.docker.com/get-started/get-docker/) and open it. Wait until it says it is running.
2. Get a copy of the project folder.
3. Open a terminal in that folder. On Windows, right-click inside the folder and choose **Open in Terminal**.

If you prefer to run it without Docker, see [Start it in the README](../README.md#start-it).

## 2. Prepare the settings files

Do this before you search. The app starts without any personal details. Anything you leave empty is left out of the scores, and you answer it yourself when you apply.

Make your own copies of the two settings files:

```powershell
cp config/agent.example.yml config/agent.yml
```

```powershell
cp .env.example .env
```

You can leave `config/agent.yml` as it is. You enter your cities, salary and notice period in the app itself, in [step 5](#5-run-your-first-search).

Open `.env` in a text editor such as Notepad:

| Setting | What to enter |
|---|---|
| `DB_PASSWORD` | Any password. You won't need to type it again |
| `AGENT_UI_PASSWORD` | Leave it empty to use the standard password, `jobseeker` |

Leave the other lines as they are. You can [turn on AI](#4-turn-on-ai-optional) in the app later.

Never share `.env` or `config/agent.yml`. They hold your passwords and salary.

## 3. Start the app

```powershell
docker compose up -d --build
```

The first start downloads what it needs and can take several minutes. Then open http://127.0.0.1:8080 and sign in. The username is `agent` and the password is `jobseeker`, unless you set another in `AGENT_UI_PASSWORD`. Everyone who has this guide knows the standard password, so keep the app on your own computer. If the page doesn't open, wait a minute and try again.

## 4. Turn on AI (optional)

The app works without AI, but does less:

| | Without AI | With AI |
|---|---|---|
| Find and score software jobs | Yes, using fixed rules | Yes, and the AI also reads the most promising ones |
| Find and score jobs in other professions | No | Yes |
| Research and rate companies | No | Yes |
| Find employers that are not on the built-in list | No | Yes |
| Tailored resume | No | Yes |
| Cover letter | Simple template | Written for the job |

You have three choices. Claude and OpenAI are paid services, billed separately from a claude.ai or ChatGPT subscription, and need your own API key from [Claude Console](https://platform.claude.com/settings/keys) or [OpenAI Platform](https://platform.openai.com/api-keys). The third is free:

#### Claude or OpenAI (paid)

1. Open **Settings** and go to **AI**.
2. Tick **Use AI** and choose a **Model**. The one marked "recommended" is a good start.
3. Paste your key under **Claude key** or **OpenAI key**. You only need the one that matches the model.
4. Press **Save AI settings**, then **Test connection**. The test costs next to nothing.
5. If you uploaded your resume before this, upload it again on **Home**, so the AI reads it too.

**Most tokens per search** caps how much each search can use. When a search reaches it, the rest runs without AI. To turn AI off, untick **Use AI** and save.

With Claude or OpenAI, your resume text is sent only to the provider you choose, without your email address and phone number, but with your name. With Ollama it stays on your computer.

The key is saved on this computer, and the page only ever shows its last four characters. Anyone who can open the app's files can read it, so tick **Remove the saved key** before you pass the computer on.

#### Free, on your own computer

This uses [Ollama](https://ollama.com/download). It needs no account or key, and nothing is sent off your computer.

1. Install [Ollama](https://ollama.com/download) and leave it running.
2. Open a terminal and download the model, about 3.3 GB:

   ```powershell
   ollama pull qwen3.5:4b
   ```

3. In the app, open **Settings** and go to **AI**. Tick **Use AI**, choose **Qwen 3.5 4B** and leave the key boxes empty.
4. Press **Save AI settings**, then **Test connection**. The first answer can take a few minutes.
5. Upload your resume again on **Home**, so the model reads it too.

It is slower and less accurate than the paid models, and needs a computer with 8 GB of memory or more, preferably 16 GB. It cannot search the web, so it does not research companies or find new employers, and it reads at most 10 job descriptions in a search.

### Add the job search service

Adzuna lists jobs of every profession in India. It is optional for software work, and needed for most other work, because the built-in employers are mostly technology companies.

1. Register at [developer.adzuna.com](https://developer.adzuna.com/) with your own account. You get an **application ID** and an **application key**. The free plan is limited and is for personal job search. Read its [terms](https://developer.adzuna.com/docs/terms_of_service).
2. Open **Settings**, go to **Job search service**, paste both and press **Save job search settings**.
3. Press **Test the search**. It shows how many jobs Adzuna has across India for each of your job titles. If the numbers are very low, try other titles that employers use.

Adzuna receives your job titles and cities, never your resume. Each search uses your first 6 job titles in your first 3 cities, so put the most important ones first.

## 5. Run your first search

1. On **Home**, under **Resume**, choose your resume and press **Upload**. PDF, DOC, DOCX and TXT files work.
2. Check the **Profile** page. It shows the skills it found and the job titles it will look for. If something is missing, add it to your resume and upload it again.
3. Open **Settings** and check **Job titles**. They come from your resume. Add or remove titles, one per line, or clear the box to go back to the ones from your resume. On the same page, enter your cities, salary, notice period and work authorization, and press **Save settings**. Anything you leave empty is left out of the scores, and you answer it yourself when you apply. You can change these at any time. After changing job titles, press **Search now** on **Home** to collect the new jobs.
4. Optional: on **Companies**, upload a list or type the names of companies to search first.
5. Back on **Home**, press **Search now**. A search takes a few minutes, and longer with AI on.
6. When it is done, press **Read the report**.

The app then searches again every day at 08:00 India time, if it is running.

## 6. Understand the scores

| Word | Meaning |
|---|---|
| **Match** | How well your resume fits the job, from 0 to 100. 60 or more counts as relevant |
| **Overall** | Match combined with company quality, salary, career growth and location |
| **45% known** | How much of the overall score rests on known facts. A low number means that a lot is unknown, such as the salary |
| **Tier** | How good the company is, from Tier 1 (best) to Tier 4. "Not verified" means it has not been researched |

In the lists, the number in the ring is the overall score. Green means 80 or more, amber 60 to 79, and grey below 60. A question mark means there is no score yet.

Recent jobs come first. A posting older than 30 days moves down the list, and further down the older it gets, but its score stays the same. **Old posting** marks jobs posted more than six months ago. Check that the employer is still hiring before you spend time on those.

**Outside software**, a job gets a score only after the AI has read it. Each search reads up to 50 jobs, the newest first, so a long list fills up over several searches. If a job requires a licence, registration or degree that your resume doesn't show, its match is at most 55.

**Jobs by Adzuna** come with only the start of the description. Their match is a rough one, at most 75. To get a proper score and prepare an application, open the posting, copy the whole description and paste it into the app.

Open a job to see which skills you have and which are missing. A score is a guide, so read the job description before you decide.

### Find your way around the Jobs page

- **Found by search** lists what the app collected itself. Below it, **Not scored yet** holds those still waiting for a score.
- **From your job alert emails** lists the jobs you uploaded.
- **Added by you** lists the jobs you pasted in.

To filter, set the boxes and press **Show matching jobs**. **Search**, **Tier** and **Posted within** (24 hours to 30 days) work on all three lists, but not on **Not scored yet**. **Minimum match** works only on **Found by search**. If a job you added seems to be missing, set **Posted within** back to **Any time**, because that filter hides jobs with no posting date.

## 7. Add jobs from LinkedIn, Naukri and Indeed

The app doesn't sign in to these sites or read them, because they restrict automated access. You use your own account there and bring the jobs in. There are three ways.

### Import job alert emails

1. In your own account on each site, turn on job alerts by email. See the help pages of [LinkedIn](https://www.linkedin.com/help/linkedin/answer/a511279) and [Naukri](https://www.naukri.com/alert/custom).
2. When an alert arrives, save the email as an `.eml` or `.pdf` file. For `.eml`: In Gmail on a computer, open the email, press the three dots and choose **Download message**. Other mail programs often call it **Save as** or **Download**. Outlook's `.msg` files don't work.

   For `.pdf`, open the email in your browser, choose print, and pick **Save as PDF**. Don't pick **Microsoft Print to PDF**: it drops the links, and the app needs them to tell the jobs apart. A scan or screenshot of an email doesn't work either. `.eml` is the more reliable of the two.
3. In the app, open **Jobs**, press **Add a job**, open **Upload job alert emails**, choose one or more files and press **Upload and add jobs**. They are listed under **From your job alert emails**.
4. Alerts usually leave out the job description, so these jobs have no score at first. Open one you like, press **Open the posting**, copy the whole description, paste it into the app and press **Save and score**.

Jobs you imported before are skipped. If an employer has a public job feed the app can read, the next search looks for the full posting there.

### Bring in Indeed jobs with Claude

If you use the Claude app, you can connect your own Indeed account to it and import the results.

1. In Claude, open the connectors settings, find **Indeed** and connect it.
2. Ask Claude the following, with your own job title and city:

   > Search Indeed for Senior Java Developer jobs in Pune, India. Read the details of each job. Then give me a JSON file named jobs.json: a list where each entry has title, company, location, url, salary and description. Copy the description in full and copy each url exactly. Leave out anything Indeed didn't return. Don't fill in missing details.

3. Save the file as `jobs.json` and upload it under **Upload job alert emails**.

Jobs with a full description are scored at once. They are marked **Not verified**, so open the posting before you apply.

### Paste one job

1. Open **Jobs**, press **Add a job** and open **Paste one job from any website**.
2. Fill in the company, title, location and link, and paste the full job description.
3. Press **Save job and check my match**. The job is listed under **Added by you**.

The round **i** next to each of these buttons explains what it does.

## 8. Apply

After a search, the app prepares up to five applications for jobs with a match of 80 or more. It skips jobs you imported or pasted in, and postings older than six months. For those and any other job, open it and press **Prepare application**.

The number beside **Applications** in the menu shows how many are waiting for you.

The buttons at the top of **Applications** filter the list. **Applied** shows every job you have applied for.

1. Open **Applications** and choose one marked **Approval pending**.
2. Read the resume, cover letter and form answers. Anything marked **You must answer this** is for you to answer on the employer's form.
3. Edit the cover letter if you like, and press **Save changes**.
4. Press **Approve this package**. This doesn't send anything.
5. Press **Open the application page** and apply on the employer's site.
6. Come back, type the confirmation number or message you received, and press **I have applied**.

You can record recruiter details, interviews and follow-up dates on the same page. **Download as Excel** on the Applications page gives you the whole list.

## Stop, start and update

Stop the app. Your data is kept:

```powershell
docker compose stop
```

Start it again:

```powershell
docker compose start
```

After you change `config/agent.yml`:

```powershell
docker compose restart agent
```

After you change `.env` or get a newer version of the project, run the command from [step 3](#3-start-the-app) again.

**Don't run `docker compose down -v`** unless you want to delete your resume, jobs and applications for good.

## If something goes wrong

| Problem | What to do |
|---|---|
| "Cannot connect to the Docker daemon", or a similar message | Open Docker Desktop, wait until it is running, and try again |
| The page doesn't open | Wait a minute, then try again. If it still fails, run `docker compose logs agent` and read the last lines |
| "port is already allocated" | Another program uses port 8080. Close it, or change `127.0.0.1:8080:8080` to `127.0.0.1:8090:8080` in `docker-compose.yml` and open http://127.0.0.1:8090 |
| The username or password is wrong | Use `agent` and `jobseeker`. If you set `AGENT_UI_PASSWORD` in `.env`, use that one, and run the command from step 3 again after changing it |
| "Not set yet" on the Home page | Open **Settings**, fill in what it names and press **Save settings** |
| "This PDF has no clickable job links" | Save the email again with **Save as PDF** in your browser's print window, or download it as `.eml` |
| An import finds no jobs, or misses some | The site may have changed how its emails look. Paste those jobs in one by one |
| "AI is off" on the Home page | Open **Settings**, tick **Use AI** under **AI** and press **Save AI settings** |
| "Ollama could not be reached or took too long" | Open Ollama, then test again. The first answer can take a few minutes |
| "Ollama does not have the model" | Run the `ollama pull` command that the message shows |
| **Test connection** fails | "Rejected the credentials" means the key is wrong or was deleted, so paste a new one. If the credit is used up, add credit with the provider |
| Few or no jobs | On **Jobs**, lower **Minimum match**. Check your cities under **Settings**. Under **Job titles** there, add other titles that employers use for your work. For work outside software, [add the job search service](#add-the-job-search-service) and turn on AI |
| "I could not tell from your resume which jobs to look for" | Open **Settings** and enter your job titles. For work outside software, turn on AI first, then upload your resume again |
| Jobs stay under **Not scored yet** | From an alert email: paste the description in. Outside software: AI must be on, and each search reads up to 50 more jobs |
| **Test the search** says Adzuna rejected the ID or key | Copy both again from your Adzuna account. They are two different values |
| Adzuna's limit is used up | Wait and search again later. The free plan limits how much you can search |
| It didn't search this morning | The app and the computer must be on at 08:00 India time. Press **Search now** instead |
