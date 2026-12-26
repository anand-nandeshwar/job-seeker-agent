# Publishing guide

This publishes the app as a Docker image, so that others can download it and run it **on their own computers**. It does not put the app on a website. Don't host this version online: it has one user and a password that everyone knows.

## 0. Before you publish

| Check | What to do |
|---|---|
| **No personal details in the code** | Check that test files, sample files and settings hold only made-up values. Git keeps older versions too, so anyone who can see a public repository can read its history |
| Your commit email | Commits carry an author email, visible to anyone who can see the repository |
| Your name and LinkedIn link | The login page and menu show them to everyone who runs the image |
| Licence | The project is under the [MIT licence](../LICENSE): others may use and change it if they keep your copyright notice. Commit `LICENSE` before you publish |
| Private files | The image holds only the built app. Your resume, keys, `.env` and `config/agent.yml` are not in it. Never publish with `docker commit`, which copies a running container |
| Job data terms | Each person uses their own Adzuna and AI keys, under those services' terms. Never put yours in the image |

## 1. Test the image on your computer

With Docker Desktop running, in the project folder:

```powershell
docker build -t job-seeker-agent .
```

```powershell
docker run -d --name job-seeker-test -p 127.0.0.1:8085:8080 -v jobseeker-test:/app/data job-seeker-agent
```

Open http://127.0.0.1:8085, sign in with `agent` / `jobseeker`, upload a made-up resume and press **Search now**. You should start with an empty app. Then remove the test:

```powershell
docker rm -f job-seeker-test
```

```powershell
docker volume rm jobseeker-test
```

Now choose **one** of the two ways below. The first is recommended: GitHub builds the image for both Intel/AMD computers and Apple Silicon Macs, and you need no access token.

## 2. Way A: GitHub Container Registry, built by GitHub

1. The workflow is in [`.github/workflows/publish.yml`](../.github/workflows/publish.yml). It runs only when you push a tag that starts with `v`.
2. Make sure your latest commits are on GitHub:

   ```powershell
   git push origin main
   ```

3. Tag a version. **This is the step that publishes.**

   ```powershell
   git tag v0.1.0
   ```

   ```powershell
   git push origin v0.1.0
   ```

4. On GitHub, open **Actions** and wait for **publish-image** to turn green.
5. Open your GitHub profile, then **Packages**, then **job-seeker-agent**. A new package [starts as private](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry). To let anyone download it, go to **Package settings**, **Change visibility**, **Public**. A public package can't be made private again.

Your image is then `ghcr.io/your-github-name/job-seeker-agent:0.1.0`, with your own GitHub name.

## 3. Way B: Docker Hub, built on your computer

1. Create an account at [Docker Hub](https://hub.docker.com/), then **Create repository** named `job-seeker-agent`. Pick **Public** or **Private**.
2. Create an [access token](https://app.docker.com/settings/personal-access-tokens) with **Read & Write** permission.
3. Sign in. When asked for a password, paste the token. Replace `yourname` in these commands.

   ```powershell
   docker login -u yourname
   ```

4. Build for both kinds of computer and publish. **This is the step that publishes.**

   ```powershell
   docker buildx build --platform linux/amd64,linux/arm64 -t yourname/job-seeker-agent:0.1.0 -t yourname/job-seeker-agent:latest --push .
   ```

## 4. What to send to the people who use it

Use your image name in place of the one below. They need only [Docker Desktop](https://docs.docker.com/get-started/get-docker/).

```powershell
docker run -d --name job-seeker -p 127.0.0.1:8080:8080 -v jobseeker-data:/app/data ghcr.io/your-github-name/job-seeker-agent:latest
```

Then they open http://127.0.0.1:8080 and sign in with `agent` / `jobseeker`. Tell them:

- Keep `127.0.0.1:` in the command, so that nobody else can reach their copy.
- Upload their own resume, then fill in **Settings**.
- AI and Adzuna are optional and use their own keys. Software work needs neither.
- Send them the [user guide](USER-GUIDE.md) for everything from step 4 on.

## 5. Publish an update

Commit and push your changes. Then, for way A, tag the next version (`v0.1.1`) and push the tag. For way B, run the build command again with the new number.

Users update like this. Their data stays in the volume.

```powershell
docker pull ghcr.io/your-github-name/job-seeker-agent:latest
```

```powershell
docker rm -f job-seeker
```

Then they run the `docker run` command from step 4 again.

## If something goes wrong

| Problem | What to do |
|---|---|
| "denied" or "unauthorized" on push | Sign in again. Check that the image name starts with your own account name and that the token can write |
| Others get "unauthorized" on pull | The package or repository is still private |
| The workflow fails at `mvn -B verify` | A test failed. Run `mvn verify` on your computer and fix it first |
| "multi-platform build is not supported" | Update Docker Desktop, which [supports it by default](https://docs.docker.com/build/building/multi-platform/) in current versions |
| Port 8080 is busy | Use `-p 127.0.0.1:8085:8080` and open port 8085 |
