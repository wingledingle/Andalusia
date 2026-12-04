# Silpa Gallery server (Supabase)

The app's online gallery runs on a free Supabase project. The app works fully without it;
the Gallery tab and "Post to Gallery" only appear when the keys below are present.

## Set up (about 10 minutes)
1. Create a project at supabase.com (free tier is fine). Pick a region near your users.
2. **SQL Editor → New query**: paste `supabase/migrations/0001_gallery.sql`, run it. Then do the same with
   `supabase/migrations/0002_social.sql` (follows, collections, featured posts, timelapses, tag search), then
   `supabase/migrations/0003_safety.sql` (mature-content filter with age check, automatic screening).
3. **Authentication → Sign In / Providers**: turn on **Allow anonymous sign-ins**
   (people get a private account the first time they like, comment or post; no email needed).
4. **Project Settings → API**: copy the **Project URL** and the **anon public** key into
   `keystore.properties`:
   ```
   supabaseUrl=https://YOUR-PROJECT.supabase.co
   supabaseAnonKey=eyJ...
   ```
   The anon key is safe to ship in the app: every table is protected by row-level security.
   Never put the `service_role` key in the app.
5. Rebuild (`./gradlew bundleRelease`). The Gallery tab appears.

## Moderating (required by Google Play)
Every new post starts as **pending** and is invisible to everyone except its author.
- **Table Editor → `moderation_queue`** lists pending posts and posts hidden by reports.
- Open the image with the public URL `https://YOUR-PROJECT.supabase.co/storage/v1/object/public/artworks/<image_path>`.
- Approve: in **Table Editor → posts**, set `status` to `approved` (or `rejected`). Or in SQL:
  ```sql
  update posts set status = 'approved' where id = '...';
  ```
- **Featured feed:** set `featured` to `true` on an approved post to show it in Featured.
- Reports are in the `reports` table. Three reports automatically hide a post or comment;
  review and either restore it (`status = 'approved'`) or delete it.
- **Automatic screening:** every new post is checked as it arrives. `auto_flags` in the queue shows why:
  `text:<word>` (a listed word in the title, description or tags), `device:mature` / `device:skin`
  (the app's on-device image check) and `new-account`. The most-flagged posts are listed first.
  Edit the word list in **Table Editor → `screen_terms`**: `flag` only tells you, `mature` also marks the
  post mature, `reject` refuses the post outright.
- **Mature posts:** set `mature` to `true` on anything with nudity, sexual themes or gore. Mature posts
  are only shown to signed-in people who gave a date of birth showing they're 18+ and turned
  "Show mature content" on. Everyone else, including signed-out visitors, never receives them.
- To ban someone, delete their user in **Authentication → Users** (their posts, comments and
  likes are removed with them).

Check the queue regularly. Play expects ongoing moderation and responsiveness to reports.

## Testing the schema locally
`test/` contains a stand-in for Supabase's auth/storage schemas and behavioural tests:
```
createdb silpa_test
psql -d silpa_test -f test/supabase_stub.sql -f supabase/migrations/0001_gallery.sql -f supabase/migrations/0002_social.sql -f test/scenarios.sql
# social features, on a fresh database:
psql -d silpa_social -f test/supabase_stub.sql -f supabase/migrations/0001_gallery.sql -f supabase/migrations/0002_social.sql -f test/scenarios_social.sql
# mature content and screening, on a fresh database:
psql -d silpa_safety -f test/supabase_stub.sql -f supabase/migrations/0001_gallery.sql -f supabase/migrations/0002_social.sql -f supabase/migrations/0003_safety.sql -f test/scenarios_safety.sql
```
It ends with `ALL GALLERY SCENARIOS PASSED`.
