# Lab Spring Boot → Docker → Kubernetes (kind) → Helm

Objectif : construire l'image d'une appli Spring Boot, la scanner, la déployer
sur ton cluster kind `dev` avec Helm, gérer config + secret, faire un upgrade,
un rollback, puis provoquer et réparer des pannes.

Durée : ~5 h. Toutes les commandes se lancent dans ton terminal WSL.

```
springboot-helm-lab/
├── app/                      ← l'application + Dockerfile
│   ├── Dockerfile
│   ├── pom.xml
│   └── src/main/...          ← code Java + application.properties
└── chart/demo-app/           ← le chart Helm
    ├── Chart.yaml            ← identité du chart (version, appVersion)
    ├── values.yaml           ← valeurs par défaut (dev)
    ├── values-prod.yaml      ← surcharge "prod"
    └── templates/            ← modèles : deployment, service, configmap, secret
```

---

## Étape 0 — Préparation (15 min)

```bash
# Dézipper le lab dans ton dossier projets
cd ~/projets
unzip ~/Downloads/springboot-helm-lab.zip     # adapte le chemin si besoin
cd springboot-helm-lab

# Installer Helm (script officiel ; "snap" fonctionne mal sous WSL)
curl -fsSL https://raw.githubusercontent.com/helm/helm/main/scripts/get-helm-3 | bash
helm version

# Vérifier le cluster
kubectl get nodes          # dev-control-plane   Ready
kind get clusters          # doit afficher : dev
```

---

## Étape 1 — Construire l'image Docker (30 min)

```bash
cd app
docker build -t demo-app:1.0.0 .
docker images | grep demo-app
```

À comprendre en lisant le `Dockerfile` :
- **2 étapes** : Maven compile dans la 1re, l'image finale ne contient que le JRE + le jar.
- **Cache** : `pom.xml` copié avant `src` → les dépendances ne sont re-téléchargées que si le pom change.
- **Utilisateur non root** (UID 10001).
- **`MaxRAMPercentage=75`** : la JVM respecte la limite mémoire du pod.
- **Aucun secret** dans l'image.

Test rapide en local, sans Kubernetes :
```bash
docker run --rm -p 8080:8080 -e APP_API_KEY=test123 demo-app:1.0.0
# autre terminal :
curl http://localhost:8080/api/info
curl http://localhost:8080/actuator/health/liveness
# Ctrl+C pour arrêter
```

---

## Étape 2 — Scanner l'image avec Trivy (20 min)

Sans rien installer, via Docker :
```bash
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock \
  aquasec/trivy image --severity HIGH,CRITICAL demo-app:1.0.0
```
Lire le tableau : **Library**, **Vulnerability (CVE)**, **Severity**, **Installed Version**, **Fixed Version**.
Correction type : mettre à jour l'image de base ou la dépendance → reconstruire → rescanner.

Version "pipeline" (bloque si une faille CRITICAL a un correctif) :
```bash
docker run --rm -v /var/run/docker.sock:/var/run/docker.sock \
  aquasec/trivy image --severity CRITICAL --ignore-unfixed --exit-code 1 demo-app:1.0.0
echo "code retour : $?"      # 1 = le pipeline s'arrêterait
```

---

## Étape 3 — Charger l'image dans kind (5 min)

kind n'a pas accès aux images de ton Docker local : on les lui "donne".
```bash
kind load docker-image demo-app:1.0.0 --name dev
```
(En entreprise, on pousserait l'image dans un registry : Nexus, GitLab Registry, Harbor…)

---

## Étape 4 — Découvrir le chart Helm (30 min)

```bash
cd ../chart
helm lint demo-app --set secret.apiKey=abc          # vérifie le chart
helm template test demo-app --set secret.apiKey=abc # affiche les YAML générés, SANS déployer
```
Compare `templates/deployment.yaml` et le YAML généré : les `{{ .Values.xxx }}` sont remplacés
par les valeurs de `values.yaml`. **Helm = des modèles + des valeurs**, comme Ansible + Jinja2.

Teste la sécurité du secret :
```bash
helm template test demo-app
# => erreur : "secret.apiKey est obligatoire" (Helm refuse de générer sans secret)
```

---

## Étape 5 — Installer avec Helm (30 min)

```bash
kubectl create namespace lab

helm install demo demo-app -n lab --set secret.apiKey=MaCleSecrete123

helm list -n lab
kubectl get all -n lab
kubectl get pods -n lab -w        # attendre 2/2 Running et READY 1/1 (Ctrl+C)
```

Tester :
```bash
kubectl port-forward svc/demo-demo-app 8080:80 -n lab
# autre terminal :
curl http://localhost:8080/api/info      # lance-le plusieurs fois : le champ "pod" change
```

Regarder le secret :
```bash
kubectl get secret demo-demo-app-secret -n lab -o yaml
kubectl get secret demo-demo-app-secret -n lab -o jsonpath='{.data.APP_API_KEY}' | base64 -d; echo
```
→ **base64 n'est pas du chiffrement** : d'où Vault / External Secrets / chiffrement etcd en entreprise.

---

## Étape 6 — Upgrade, historique, rollback (30 min)

**a) Changer la config** (sans changer l'image) :
```bash
helm upgrade demo demo-app -n lab --reuse-values --set config.message="Message modifié v2"
kubectl get pods -n lab -w        # les pods sont remplacés un par un (rolling update)
```
Les pods redémarrent seuls grâce à l'annotation `checksum/config`.

**b) Nouvelle version de l'application** :
1. Modifie un texte dans `InfoController.java` (ex : ajoute `r.put("nouveaute", "v1.1");`)
2. Reconstruis et charge :
```bash
cd ../app && docker build -t demo-app:1.1.0 . && kind load docker-image demo-app:1.1.0 --name dev
cd ../chart
helm upgrade demo demo-app -n lab --reuse-values --set image.tag=1.1.0
```

**c) Historique et rollback** :
```bash
helm history demo -n lab
helm rollback demo 1 -n lab       # retour à la révision 1
helm history demo -n lab          # le rollback crée une NOUVELLE révision
```

**d) Environnement "prod"** :
```bash
helm upgrade demo demo-app -n lab --reuse-values -f demo-app/values-prod.yaml
kubectl get pods -n lab           # 3 pods
```

---

## Étape 7 — Pannes volontaires (1 h) — LE plus utile pour lundi

Pour chaque panne : **observer** (`get pods`), **diagnostiquer** (`describe` → section Events, `logs`),
**réparer** (souvent `helm rollback`).

### Panne 1 : ImagePullBackOff (mauvais tag)
```bash
helm upgrade demo demo-app -n lab --reuse-values --set image.tag=9.9.9
kubectl get pods -n lab                       # ErrImagePull / ImagePullBackOff
kubectl describe pod <nom-du-pod> -n lab      # Events : image "demo-app:9.9.9" not found
helm rollback demo -n lab                     # retour à la révision précédente
```
👉 Remarque : grâce à `maxUnavailable: 0`, les anciens pods restent en service → **pas de coupure**.

### Panne 2 : CreateContainerConfigError (secret inexistant)
```bash
helm upgrade demo demo-app -n lab --reuse-values \
  --set secret.create=false --set secret.existingName=secret-qui-nexiste-pas
kubectl get pods -n lab
kubectl describe pod <nom-du-pod> -n lab      # Events : secret "secret-qui-nexiste-pas" not found
helm rollback demo -n lab
```

### Panne 3 : CrashLoopBackOff / OOMKilled (mémoire trop basse)
```bash
helm upgrade demo demo-app -n lab --reuse-values \
  --set resources.limits.memory=64Mi --set resources.requests.memory=64Mi
kubectl get pods -n lab -w
kubectl describe pod <nom-du-pod> -n lab      # Last State: Terminated, Reason: OOMKilled (ou Error)
kubectl logs <nom-du-pod> -n lab --previous   # ex : java.lang.OutOfMemoryError
helm rollback demo -n lab
```

### Panne 4 : sonde mal configurée (redémarrages en boucle)
```bash
helm upgrade demo demo-app -n lab --reuse-values --set probes.liveness.path=/mauvais-chemin
kubectl get pods -n lab -w                    # RESTARTS augmente
kubectl describe pod <nom-du-pod> -n lab      # Liveness probe failed: HTTP probe failed with statuscode: 404
helm rollback demo -n lab
```

### Panne 5 : Pending (pas assez de ressources)
```bash
helm upgrade demo demo-app -n lab --reuse-values --set resources.requests.cpu=50
kubectl get pods -n lab                       # Pending
kubectl describe pod <nom-du-pod> -n lab      # Events : Insufficient cpu
helm rollback demo -n lab
```

---

## Étape 8 — Nettoyage

```bash
helm uninstall demo -n lab
kubectl delete namespace lab
```

---

## Ce que tu pourras dire lundi (honnêtement)

> « Pour préparer cet entretien, j'ai monté un lab complet : une application Spring Boot
> conteneurisée avec un Dockerfile multi-étapes et un utilisateur non root, scannée avec Trivy,
> puis déployée sur Kubernetes avec un chart Helm que j'ai pris en main : ConfigMap, Secret injecté
> au démarrage, sondes startup/liveness/readiness, rolling update, upgrade et rollback.
> J'ai aussi provoqué volontairement les pannes classiques — ImagePullBackOff, secret manquant,
> OOMKilled, sonde en échec, Pending — pour m'entraîner au diagnostic avec describe et logs. »

## Mémo commandes Helm

| Commande | Rôle |
|---|---|
| `helm lint <chart>` | vérifier le chart |
| `helm template <nom> <chart>` | voir le YAML généré sans déployer |
| `helm install <nom> <chart> -n <ns>` | installer |
| `helm upgrade <nom> <chart> --reuse-values --set x=y` | mettre à jour |
| `helm upgrade --install ...` | installe si absent, sinon met à jour (utilisé en CI/CD) |
| `helm list -n <ns>` | releases installées |
| `helm history <nom> -n <ns>` | historique des révisions |
| `helm rollback <nom> [révision] -n <ns>` | revenir en arrière |
| `helm get values <nom> -n <ns>` | valeurs utilisées |
| `helm uninstall <nom> -n <ns>` | désinstaller |
