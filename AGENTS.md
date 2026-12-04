# Règles strictes d'appel d'outils OpenCode
- Pour lire un fichier, utilise EXCLUSIVEMENT le paramètre `filePath` (jamais `path`) : `read` avec `{"filePath": "chemin/relatif/du/fichier"}`.
- Pour modifier un fichier, utilise EXCLUSIVEMENT le paramètre `filePath` (jamais `path`).
- N'affiche jamais de JSON d'appel d'outil dans le texte de ta réponse.
- 
## Édition de fichiers
- Utilise toujours `edit` (modification ciblée d'un bloc de code) plutôt que `write` (réécriture complète du fichier) pour ne pas saturer la limite de tokens en sortie.