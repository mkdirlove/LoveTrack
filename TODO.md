# TODO

## Gaps for a public release

- [ ] **Forgot password.** Someone who forgets their password can't recover the account in the app yet.
- [x] **Privacy policy.** Written in [PRIVACY.md](PRIVACY.md). Still to do: add a contact email in section 9.
- [ ] **Delete stored files with the account.** Account deletion removes database rows, but photos, videos and voice notes in the `moments` and `chat-media` buckets stay in storage. Remove the files the user uploaded.
- [ ] **Sign-up abuse and rate limits.** Sign-ups are open to anyone with an email address. Supabase's free tier has email rate limits.
