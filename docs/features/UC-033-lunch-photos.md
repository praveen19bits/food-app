# Lunch photos

> **Use cases:** UC-033, UC-034, UC-035, UC-036, UC-037 · **Requirements:** FR-PHO-01 to FR-PHO-05 · **Status:** COMPLETED
> **Key code:** [PhotoController](../../src/main/java/com/roulette/food_app/controller/PhotoController.java), [PhotoService](../../src/main/java/com/roulette/food_app/service/PhotoService.java), [PhotoImage](../../src/main/java/com/roulette/food_app/service/PhotoImage.java), [S3PhotoStorage](../../src/main/java/com/roulette/food_app/service/S3PhotoStorage.java)

## Overview

Members add photos of their lunch to a round (FR-PHO-01). The feed shows small previews, and the full photo loads only when somebody opens it (FR-PHO-02). A photo may have up to 10 MB (FR-PHO-04) and is removed after 90 days (FR-PHO-05).

The files are in a storage with the S3 protocol. Locally and in the lab cluster that is SeaweedFS, which runs next to the app, so no AWS account is needed.

## How to use it

| Method and path | Success | Errors |
|---|---|---|
| `POST /api/rounds/{roundId}/photos`, form field `file` | `201` | `400` not a JPEG or PNG, or over 50 megapixels; `413` over 10 MB |
| `GET /api/rounds/{roundId}/photos` | `200`, 60 photos, newest first | |
| `GET /api/photos/{photoId}/preview` | `200`, a JPEG | |
| `GET /api/photos/{photoId}` | `200`, the original file | |

All are for members of the round's group and respond `404` to everyone else, and `503` if the storage is needed but can't be reached. For `cookies.txt` and `$TOKEN`, see [Groups and invitations](UC-004-groups-and-invitations.md#how-to-use-it).

```bash
curl -b cookies.txt -H "X-XSRF-TOKEN: $TOKEN" -F file=@lunch.jpg http://localhost:8080/api/rounds/5/photos
```

```json
{"id":7,"uploadedBy":"Asha Rao","uploadedAt":"2026-12-25T07:40:12.345678Z",
 "previewUrl":"/api/photos/7/preview","url":"/api/photos/7"}
```

`GET /api/rounds/5/photos` returns:

```json
{"photos":[{"id":7,"uploadedBy":"Asha Rao","uploadedAt":"2026-12-25T07:40:12.345678Z",
            "previewUrl":"/api/photos/7/preview","url":"/api/photos/7"}],
 "removed":false,"nextBefore":null}
```

If `nextBefore` is a number, `?before=<number>` returns the next page. `removed` tells that the round had photos that are no longer kept.

## How it works

```mermaid
sequenceDiagram
    participant B as Browser
    participant T as Spring MVC and Tomcat
    participant S as PhotoService
    participant O as Photo storage
    participant D as PostgreSQL

    B->>T: POST photo
    alt over 10 MB
        T-->>B: 413 "Photo is too large (max 10 MB)"
    end
    T->>S: file, buffered on disk
    S->>S: read the header, check type and size in pixels
    S->>S: create the 480-pixel preview
    S->>O: store the original and the preview
    S->>D: save the row
    S-->>B: 201
```

1. **Spring MVC** enforces the size limit (`spring.servlet.multipart.max-file-size`) before our code runs.
2. **`PhotoImage` `read()`** recognizes the format from the file's content. Its name and the type the browser claims don't matter.
3. **`PhotoService` `upload()`** stores the files first and the row last, so a row never refers to files that are missing. If something fails, it deletes what it stored. No database transaction is open while it waits for the storage.
4. **Browsers keep photos** for seven days (`Cache-Control: private, immutable`), because a photo never changes.

`PhotoService` `removeExpired()` runs every hour. It deletes the files of photos older than 90 days and keeps the rows, from which the feed knows to say "Photos no longer available".

**Members far away (UC-035).** With `PHOTOS_PUBLIC_BASE_URL` set to a CDN in front of the bucket, the feed contains addresses of the CDN, and photos no longer pass through the app.

## Business rules and behaviour

- JPEG or PNG, up to exactly 10 MB, kept for 90 days (BR-14).
- At most 50 megapixels, because a small file can unpack to an enormous image.
- Two images are processed at a time per server; others wait.
- If the storage is down, only photos are affected. Voting and everything else go on.

## Design decisions

| Decision | Alternatives | Why | Trade-off |
|---|---|---|---|
| Object storage | Files in PostgreSQL | Keeps the database small and allows a CDN | One more system to run |
| The app serves photos by default | Public addresses | Only members can open them | Every photo passes through the app |
| Previews are created during the upload | Later, in a job | The feed is complete at once | The upload takes a little longer |

## Data model

`photo`; see the [database design](../database-design.md#db-10). The files are `photos/<uuid>` and `previews/<uuid>` in the bucket.

## Configuration

| Variable | Default | Meaning |
|---|---|---|
| `PHOTOS_S3_ENDPOINT` | `http://localhost:8333` | Address of the storage |
| `PHOTOS_S3_REGION` | `us-east-1` | Region, which the protocol requires |
| `PHOTOS_S3_BUCKET` | `food-app-photos` | Bucket |
| `PHOTOS_S3_ACCESS_KEY`, `PHOTOS_S3_SECRET_KEY` | The local storage's keys | Credentials. Set your own everywhere but locally |
| `PHOTOS_S3_CREATE_BUCKET` | `true` | Creates the bucket at startup if it is missing |
| `PHOTOS_PUBLIC_BASE_URL` | Empty | Address of a CDN in front of the bucket |

The property `app.photos.retention` (`90d`) sets how long photos are kept. The app needs room in `/tmp`: every upload in progress takes up to 11 MB.

## Security

- **An unusual image can use up a server's memory.** The limits on pixels and on simultaneous processing assume up to 200 MB per image. Some images need more. The container stops when it runs out of memory, so a member could take down a server. The fix is to estimate the memory an image needs before unpacking it, and to refuse it if that is too much.
- Original photos keep their metadata, which can include the place where they were taken. Previews don't.
- With a CDN, whoever knows a photo's address can open it. The addresses are random.
- An outsider who tries photo IDs gets `404` either way, but the message differs between a photo that exists and one that doesn't.

## Testing

All in [PhotoTests](../../src/test/java/com/roulette/food_app/controller/PhotoTests.java), with a real SeaweedFS in Docker:

| Use case | Tests |
|---|---|
| UC-033, UC-034 | `uploadedPhotoAppearsInThatRoundsFeedAsASmallPreview`, `pngIsAccepted`, `otherFilesAreRejectedWhateverTheirName`, `photosAreHiddenFromOutsiders` |
| UC-036 | `photoOfExactly10MbIsAccepted`, `largerPhotoIsRejectedAndNotAdded` |
| UC-037 | `photosAreRemovedAfter90Days` |
| UC-035 | None. Loading times in distant regions can't be tested locally |

```bash
sh mvnw test -Dtest=PhotoTests
```

## Limitations and future work

- The memory problem described under Security.
- The bucket is created only when the app starts. If the storage starts later and has no bucket yet, uploads fail until the app is restarted.
- If the files of one expired photo can't be deleted, the job stops there and tries again an hour later. Photos behind it are not removed until that works.
- Uploads and downloads have no limit on how many threads they use, so a very slow storage can slow down the whole server.
- Members can't delete photos.

## Related

- [Requirements](../requirements.md): UC-033 to UC-037
- [PRD](../PRD.md): section 6.8, Photos
- [Rounds](UC-012-rounds.md)

## History

- 2026-12-26 · UC-033 to UC-037 · first version
