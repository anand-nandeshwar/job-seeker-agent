# Roadmap

What comes next, in order. The order can change.

## The goal

One place where any job seeker uploads a resume and sees matching jobs from everywhere, in one list without duplicates.

## 1. Any profession (built, needs a real test)

The app now reads a resume of any profession with AI, takes the job titles from it, searches Adzuna, and scores each job by what it asks for, including licences and certificates. Software resumes work as before, with or without AI. So far this has been tested only with stand-ins for Adzuna and the AI.

- [x] Add [Adzuna](https://developer.adzuna.com/docs/search) as a job source, with each user's own key
- [x] Let AI work out the profession and job titles from the resume
- [x] Score jobs by their own requirements, with licences and certificates as must-haves
- [ ] Check Adzuna's coverage of India with a real key, for five professions: nurse, accountant, teacher, sales and mechanical engineer. **The next steps depend on this.**
- [ ] Try resumes from those professions with a real AI key
- [ ] Ask Adzuna whether personal use of an app with a login needs a commercial licence. Its [terms](https://developer.adzuna.com/docs/terms_of_service) ask for one when listings are shown behind a login
- [ ] Consider [Jooble](https://in.jooble.org/api/about) as a second source. Its terms are not checked yet

## 2. Accounts and hosting

Today the app is for one person on their own computer. A portal for everyone needs:

- [ ] User accounts, with each person's resume, jobs, applications and settings kept separate. This comes first: today the stored data belongs to no one, so everyone who signed in would see the same resume
- [ ] Each user's API keys kept separately and encrypted
- [ ] Sign in with Google, tested on `http://localhost:8080` before hosting
- [ ] Remove the standard local password (`agent` / `jobseeker`) before the app is hosted
- [ ] Sign in with LinkedIn, after Google
- [ ] A way for people to delete their account and data
- [ ] A domain with HTTPS, a privacy policy and terms of use
- [ ] Hosting, backups and a security review
- [ ] Compliance with India's data protection law
- [ ] A licence from the job search services for public use
- [ ] A trial with 10 to 20 people

**Needed for the sign-ins:** an app registered in the [Google Cloud Console](https://console.cloud.google.com/) and one in the [LinkedIn Developer Portal](https://www.linkedin.com/developers/apps) with the product [Sign in with LinkedIn using OpenID Connect](https://learn.microsoft.com/en-us/linkedin/consumer/integrations/self-serve/sign-in-with-linkedin-v2). Each gives a client ID and a client secret. Keep the secrets out of git.

Both sign-ins give only the person's name, email and photo. LinkedIn sign-in does not give access to LinkedIn jobs.

To decide first: where to host it, the budget, and who pays for AI, since users of a public portal won't bring their own key.

## 3. Job alerts from email

Today users save each alert email and upload it. Reading the inbox would do that for them.

- [ ] Gmail: enter the address and a Google app password in **Settings**. The app password needs 2-Step Verification
- [ ] Outlook: sign in through Microsoft, because Outlook [no longer accepts app passwords](https://support.mozilla.org/en-US/kb/microsoft-oauth-authentication-and-thunderbird-202) for this. It needs an app registered with Microsoft
- [ ] For both: read only the LinkedIn, Naukri and Indeed emails, without marking, moving or deleting anything. Check with the daily search or on request, and skip jobs already listed
- [ ] Tell users before they connect that the access covers their whole mailbox, and encrypt what is saved
- [ ] Check the reader against real alert emails first
- [ ] For the hosted portal, check what Google and Microsoft require before an app may read other people's mail
- [ ] As an alternative in the portal, give each user a private email address in the portal. LinkedIn, Naukri and Indeed alerts forwarded there are added to their list automatically

## 4. Partnerships

- [ ] Approach Naukri and other portals about official access to their listings, once there are users

## Later

- **Reminders:** show follow-ups that are due on the Home page, and optionally email the user when the daily search finds strong matches.
- **More employers:** read more career sites, such as those on Workday, where their rules allow it.
- **Interview preparation:** likely questions and topics to revise for each job. Needs AI.
- **Docker image:** published as `ghcr.io/anand-nandeshwar/job-seeker-agent:latest`. A new version tag publishes an update.

## Still to test with real data

- Adzuna, Claude and OpenAI with real keys
- The free model with a real Ollama install
- A real resume
- Real alert emails from LinkedIn and Naukri

## Not planned

- **Signing in to LinkedIn or Naukri to read jobs.** LinkedIn's [user agreement](https://www.linkedin.com/legal/user-agreement) forbids automated access and account sharing, and Naukri's [terms](https://www.naukri.com/termsconditions) prohibit scraping. It would put users' accounts and passwords at risk.
- Submitting applications, scraping job sites, or getting around CAPTCHAs.
