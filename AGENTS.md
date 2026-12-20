# Règles strictes d'appel d'outils OpenCode
- Pour lire un fichier, utilise EXCLUSIVEMENT le paramètre `filePath` (jamais `path`) : `read` avec `{"filePath": "chemin/relatif/du/fichier"}`.
- Pour modifier un fichier, utilise EXCLUSIVEMENT le paramètre `filePath` (jamais `path`).
- N'affiche jamais de JSON d'appel d'outil dans le texte de ta réponse.

## Analyse de dépendances et vulnérabilités Maven
- Ne lance JAMAIS `mvn dependency:tree` ou `mvn verify` sans filtre sur la sortie.
- Pour trouver d'où vient un jar vulnérable, utilise toujours :
  `mvn dependency:tree -Dincludes=groupId:artifactId -q`
- Sous PowerShell, ajoute `| Select-Object -First 40` pour limiter la sortie.
- Utilise `read` avec ciblage ou `grep` pour trouver la version dans le `pom.xml` avant de modifier avec `edit` (jamais `write` complet).

## Édition de fichiers
- Utilise toujours `edit` (modification ciblée d'un bloc de code) plutôt que `write` (réécriture complète du fichier) pour ne pas saturer la limite de tokens en sortie.