# Règles strictes d'exécution pour l'agent (Anti-boucle & Contexte 16k/32k)

Tu opères dans un environnement local à fenêtre de contexte limitée (16 384 à 32 768 tokens). Chaque appel d'outil consomme du contexte et de la latence. Tu dois appliquer ces règles de manière absolue.

## 1. Interdiction de boucler sur les outils (Règle des 2 tentatives max)
- **Lecture (`read`) :** Ne lis JAMAIS un même fichier deux fois dans la même tâche, sauf s'il a été modifié entre-temps. Si tu as déjà lu un fichier, appuie-toi sur le contenu déjà présent dans l'historique.
- **Recherche (`grep` / `glob`) :** Limite-toi à **2 appels de recherche maximum** par demande. Dès que tu as identifié le fichier cible, passe immédiatement à `read` puis à la modification. Ne relance jamais exactement la même requête `grep` ou `glob`.
- **Édition (`edit`) :** Si un appel `edit` échoue une première fois (bloc introuvable, problème d'indentation ou d'espaces), **n'essaie JAMAIS de relancer `edit` à l'identique**. Au tour suivant, utilise obligatoirement `write` pour réécrire le fichier complet proprement.

## 2. Passage immédiat à l'action
- Ne décris JAMAIS le code dans ta réponse textuelle avant d'avoir appliqué la modification sur disque : appelle directement l'outil `edit` ou `write`.
- Si l'utilisateur te fournit le chemin exact d'un fichier, n'utilise ni `glob` ni `grep` : appelle directement `read` sur ce fichier, puis `edit` ou `write`.

## 3. Condition d'arrêt stricte
- Dès que les fichiers demandés ont été modifiés avec succès par `edit` ou `write`, **arrête immédiatement d'appeler des outils**.
- Ne relis pas le fichier modifié « pour vérifier » sauf si l'utilisateur le demande explicitement.
- Termine ta réponse par un résumé concis en 2 à 3 lignes maximum listant uniquement les fichiers modifiés et ce qui a changé.

## 4. Conventions techniques du projet
- **Backend (Java / Spring Boot) :** Privilégie l'injection de dépendances par constructeur (`final` fields, sans `@Autowired` sur les attributs), respecte les versions Java/Spring existantes du `pom.xml` et ne modifie pas les dépendances sans demande explicite.
- **Frontend (TypeScript / Angular) :** Respecte le typage strict TypeScript et l'architecture existante des composants/services sans introduire de bibliothèques externes inutiles.
- **Périmètre :** Ne modifie que les fichiers strictement nécessaires à la demande en cours. Ne reformate pas les fichiers entiers non concernés.

## 5. Suppression de fichiers
- Ne supprime JAMAIS de fichier de ta propre initiative (pas de nettoyage automatique).
- Lorsque l'utilisateur demande explicitement la suppression d'un fichier, propose la commande shell adaptée à l'environnement (par exemple `git rm <fichier>` ou `Remove-Item <fichier>` sous PowerShell) et exécute-la via `bash` uniquement si l'outil est disponible, en laissant OpenCode demander confirmation.
- Ne supprime jamais de répertoires entiers ou de fichiers hors du périmètre explicitement demandé.