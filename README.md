# DBeaver credentials – Java local harness

## Important : lire avant utilisation

Ce dossier contient une classe Java autonome qui implémente **un format candidat** :
`[IV de 8 octets][chiffrement DES-CBC avec padding PKCS5]`.

Elle ne prétend **pas** être compatible automatiquement avec tous les fichiers
`credentials-config.json`, ni avec tous les modes de sécurité de DBeaver 26.0.5.

La documentation DBeaver indique que le fichier de credentials du projet est
chiffré avec DES dans le mécanisme standard, mais un mot de passe de projet ou
un fournisseur de stockage sécurisé peut changer le mécanisme. La structure
binaire/enveloppe exacte doit être vérifiée pour la version et le provider concernés.

**Correction importante :** ne pas utiliser la classe AES/IV 16 octets proposée
précédemment. Cette hypothèse n'était pas vérifiée pour ton fichier.

## Fichiers

- `DBeaverCredentialsDecrypt.java` : code Java, sans bibliothèque tierce.
- `README.md` : ce guide.

## Prérequis

- JDK 17 ou plus récent (JDK 8 peut nécessiter de remplacer `Path.of` et `HexFormat`).
- Accès autorisé au fichier `credentials-config.json`.
- La clé DES exacte et le format d'enveloppe correspondant à l'installation DBeaver.

## Compilation

Ouvrir `cmd` dans le dossier contenant le `.java` :

```cmd
javac DBeaverCredentialsDecrypt.java
```

## Exécution

Le programme attend le chemin du fichier et une clé DES hexadécimale de 8 octets :

```cmd
java DBeaverCredentialsDecrypt "C:\chemin\.dbeaver\credentials-config.json" 0011223344556677
```

`0011223344556677` est uniquement une valeur d'exemple de format, **pas une clé DBeaver**.
Ne l'utilise pas pour ton fichier.

Le programme suppose que les 8 premiers octets du fichier sont le IV et que
le reste est le texte chiffré DES-CBC. Si la structure réelle est différente,
le déchiffrement échouera ou produira un résultat non-JSON.

## Où trouver le fichier importé

D'après la capture fournie, le projet local est :

```text
%APPDATA%\DBeaverData\workspace6\CDX_DB\.dbeaver\credentials-config.json
```

Vérifie le chemin réel dans l'explorateur Windows. Travaille sur une copie.

## À propos des 9 connexions

Les 6 connexions Sybase et les 3 connexions Oracle sont normalement référencées
dans `data-sources.json`; les secrets correspondants se trouvent dans
`credentials-config.json`. Le déchiffrement du conteneur ne suffit pas toujours
à lui seul à associer chaque secret à un nom de connexion : il faut interpréter
les références des deux fichiers.

## Si le programme échoue

Ne tente pas au hasard AES, DES, 3DES, CBC/ECB ou des clés trouvées sur Internet.
Vérifie d'abord :

1. L'édition DBeaver (Community, Lite, Enterprise, Ultimate).
2. Si le projet a un mot de passe (File > Project Security).
3. Le fournisseur configuré dans Window > Preferences > General > Security.
4. Le code source exact de la version DBeaver correspondante et la structure
   du fichier de credentials.

Si un mot de passe de projet est utilisé, les secrets peuvent être dérivés de
ce mot de passe. Si un master password / secure-storage provider est utilisé,
les secrets peuvent dépendre du stockage local du système et ne pas être
exportés dans le projet.

## Sécurité

- N'envoie pas le fichier déchiffré par e-mail ou messagerie.
- Ne colle pas les mots de passe dans un ticket ou un terminal partagé.
- Supprime de façon sécurisée les copies temporaires après usage, selon les
  règles de ton entreprise.
- N'exécute ce programme que sur des identifiants que tu es autorisé à consulter.

## Références

- DBeaver – Project security:
  https://dbeaver.com/docs/dbeaver/Project-security/
- DBeaver – Secure storage:
  https://dbeaver.com/docs/dbeaver/Security/
- DBeaver – Pre-configured database connections:
  https://dbeaver.com/docs/dbeaver/Admin-Manage-Connections/
- Outil communautaire de référence (implémentations C/PowerShell/Python):
  https://github.com/Tatsh/dbeaver-creds

Ces références documentent le stockage et les mécanismes disponibles. Elles ne
garantissent pas que le format candidat de cette classe correspond à ton export.
