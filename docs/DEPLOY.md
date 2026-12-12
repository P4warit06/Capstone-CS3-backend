# Deploy (Backend) ด้วย GitHub Actions + self-hosted runner

Flow: merge เข้า `main` → CI ผ่าน → build image บน runner ของ GitHub → push `ghcr.io/<owner>/planit-backend:sha-xxxxxxx` → **รอ Approve (Environment `production`)** → runner บน VM รัน `scripts/deploy.sh` → `docker pull` + tag `latest` + `docker compose up -d --no-deps backend` → health check (ถ้าไม่ผ่านจะ **rollback เป็น image เดิมอัตโนมัติ**)

- Workflow: `.github/workflows/deploy.yml`
- Script บน VM: `scripts/deploy.sh`
- ติดตั้ง runner บน VM: ดู [`docs/RUNNER.md`](RUNNER.md)

Rollback: Actions → "Backend Deploy" → Run workflow (branch `main`) → ใส่ tag เก่า เช่น `sha-abc1234`

## ตั้งค่าครั้งเดียว (Settings ของ repo นี้)

1. **Environments → New → `production`** เปิด _Required reviewers_ และจำกัด _Deployment branches_ เป็น `main`
2. **Variables** (Settings → Secrets and variables → Actions → Variables):
   | Variable | ค่า |
   |---|---|
   | `BACKEND_HEALTH_URL` | **บังคับ** URL ที่ VM เรียกได้ เช่น `http://localhost:8080/actuator/health` |
   | `DEPLOY_PATH` | (ไม่บังคับ) โฟลเดอร์ที่มี `docker-compose.yml` default `/opt/planit` |
   | `BACKEND_SERVICE` | (ไม่บังคับ) ชื่อ service ใน compose default `backend` |
3. **ไม่ต้องใช้ secret SSH แล้ว** ลบ `VM_HOST`, `VM_USER`, `VM_SSH_KEY`, `VM_KNOWN_HOSTS`, `VM_PORT` ออกได้
4. **Settings → Actions → General → Fork pull request workflows:** เลือก _Require approval for all external contributors_
5. **Settings → Branches:** ป้องกัน `main` (ต้องผ่าน PR + CI, ห้าม push ตรง) เพราะโค้ดบน `main` คือโค้ดที่รันบน VM
6. **บน VM:** service ใน `docker-compose.yml` ต้องใช้ `image: ghcr.io/p4warit06/planit-backend:latest` (**ตัวพิมพ์เล็กทั้งหมด**) ส่วนค่า secret ของแอปอยู่ใน `.env` บน VM ห้าม commit

## ความปลอดภัย

- Workflow ไม่มี trigger `pull_request` → โค้ดจาก PR/fork ไม่ได้รันบน VM
- deploy รันหลังมีคนกด Approve เท่านั้น และดึงเฉพาะ `scripts/deploy.sh` จาก commit ที่ผ่าน CI
- token ของ GHCR อยู่ใน Docker config ชั่วคราว ลบทิ้งหลังจบ ไม่ค้างบน VM
- `deploy.sh` ตรวจค่า input ทุกตัวก่อนใช้

อ้างอิง: [Self-hosted runners](https://docs.github.com/en/actions/hosting-your-own-runners/managing-self-hosted-runners/about-self-hosted-runners) · [Security hardening](https://docs.github.com/en/actions/security-for-github-actions/security-guides/security-hardening-for-github-actions#hardening-for-self-hosted-runners) · [Environments](https://docs.github.com/en/actions/managing-workflow-runs-and-deployments/managing-deployments/managing-environments-for-deployment) · [GHCR](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry)
