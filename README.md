# DBeaver AES Java Toolkit

## Objet

Cette classe Java déchiffre le format standard du fichier DBeaver
`credentials-config.json` avec AES-128-CBC.

L'implémentation suit le mécanisme documenté dans le projet communautaire
`Tatsh/dbeaver-creds` :

- AES-128-CBC
- clé hexadécimale `babb4a9f774ab853c96c2d653dfe544a`
- IV de 16 octets à zéro
- suppression des 16 premiers octets du flux déchiffré

La clé est publique dans les sources DBeaver. Ce mécanisme concerne le stockage
standard du projet. Il ne contourne pas un mot de passe de projet ou un stockage
spécifique Enterprise/OS si ceux-ci remplacent le mécanisme standard.

## Prérequis

- JDK 17 (la classe utilise `HexFormat` et `Path.of`).
- Autorisation de consulter les identifiants concernés.
- Le fichier `credentials-config.json` du projet importé.

Aucune dépendance externe n'est nécessaire.

## Chemin du fichier dans le cas illustré

La capture indique le projet :

`C:\Users\j50326\AppData\Roaming\DBeaverData\workspace6\CDX_DB`

Le fichier attendu est donc normalement :

`C:\Users\j50326\AppData\Roaming\DBeaverData\workspace6\CDX_DB\.dbeaver\credentials-config.json`

Vérifie le chemin réel avant l'exécution.

## Compilation sous Windows

Place `DBeaverCredentialsDecrypt.java` dans un dossier, ouvre CMD dans ce
dossier, puis lance :

```cmd
"C:\tools\jdk-17.0.12\bin\javac.exe" DBeaverCredentialsDecrypt.java
```

Cela doit créer `DBeaverCredentialsDecrypt.class`.

## Exécution

```cmd
"C:\tools\jdk-17.0.12\bin\java.exe" -cp . DBeaverCredentialsDecrypt "C:\Users\j50326\AppData\Roaming\DBeaverData\workspace6\CDX_DB\.dbeaver\credentials-config.json" "C:\Users\j50326\Downloads\credentials-decrypted.json"
```

Le programme écrit le JSON déchiffré dans le fichier de sortie. Il n'affiche
pas les mots de passe dans la console et ne modifie jamais le fichier source.

## Résultat et correspondance des connexions

Le JSON déchiffré contient les secrets et leurs identifiants internes.
Pour retrouver les noms des connexions, il faut faire correspondre ces
identifiants avec les entrées de `data-sources.json` du même dossier.

Ce programme déchiffre le conteneur des credentials ; il ne génère pas encore
un rapport consolidé des neuf connexions.

## Si cela échoue

Un échec peut signifier que :

- le fichier n'est pas le `credentials-config.json` standard ;
- le fichier est protégé par un mot de passe de projet ;
- l'édition ou la configuration utilise un mécanisme de stockage différent ;
- le fichier est incomplet ou endommagé.

Ne remplace pas les fichiers originaux. Travaille sur une copie et ne teste pas
des clés ou des IV au hasard.

## Sécurité

Le fichier de sortie contient des identifiants en clair. Garde-le sur ta machine,
ne le partage pas et supprime-le lorsque tu as terminé, conformément aux règles
de sécurité de ton entreprise.

## Références

- DBeaver Project Security:
  https://dbeaver.com/docs/dbeaver/Project-security/
- Référence d'implémentation:
  https://github.com/Tatsh/dbeaver-creds
