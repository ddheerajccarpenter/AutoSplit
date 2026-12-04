-- Auto Split: Private Storage Bucket & Access Controls for Personal UPI Receive QR Codes

insert into storage.buckets (id, name, public)
values ('payment-qrs', 'payment-qrs', false)
on conflict (id) do nothing;

-- Only household members may read QR objects stored under <household_id>/<user_id>/...
create policy "Household members can view receive QRs"
on storage.objects for select
using (
    bucket_id = 'payment-qrs'
    and public.is_household_member((storage.foldername(name))[1]::uuid)
);

-- Only the owner may upload/replace/delete their own QR object under <household_id>/<auth.uid()>/...
create policy "Owner can manage own receive QR"
on storage.objects for all
using (
    bucket_id = 'payment-qrs'
    and (storage.foldername(name))[2] = auth.uid()::text
    and public.is_household_member((storage.foldername(name))[1]::uuid)
)
with check (
    bucket_id = 'payment-qrs'
    and (storage.foldername(name))[2] = auth.uid()::text
    and public.is_household_member((storage.foldername(name))[1]::uuid)
);
