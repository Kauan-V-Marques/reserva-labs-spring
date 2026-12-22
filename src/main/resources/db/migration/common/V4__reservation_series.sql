-- Reservas semanais criadas de uma vez compartilham o mesmo series_id
ALTER TABLE reservations ADD COLUMN series_id UUID;

CREATE INDEX idx_reservations_series ON reservations (series_id);

-- Relatórios por período e a busca paginada filtram por data de início e status
CREATE INDEX idx_reservations_starts_status ON reservations (starts_at, status);
