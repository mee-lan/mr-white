mock_provider "aws" {
  mock_data "aws_subnet" {
    defaults = {
      vpc_id = "vpc-0123456789abcdef0"
    }
  }
}

variables {
  region    = "us-east-1"
  subnet_id = "subnet-0123456789abcdef0"
  ami_id    = "ami-0123456789abcdef0"
}

run "session_manager_only" {
  command = plan

  variables {
    ssm_instance_profile = "existing-operator-profile"
  }

  assert {
    condition     = length(aws_vpc_security_group_ingress_rule.operator_ssh) == 0
    error_message = "A Session Manager rehearsal must have no inbound SSH rule."
  }

  assert {
    condition     = aws_instance.staging.metadata_options[0].http_tokens == "required" && aws_instance.staging.root_block_device[0].encrypted
    error_message = "The host must require IMDSv2 and an encrypted root volume."
  }
}

run "restricted_ssh" {
  command = plan

  variables {
    ssh_source_cidr = "203.0.113.10/32"
    ssh_key_name    = "operator"
  }

  assert {
    condition     = aws_vpc_security_group_ingress_rule.operator_ssh[0].cidr_ipv4 == "203.0.113.10/32" && aws_vpc_security_group_ingress_rule.operator_ssh[0].from_port == 22 && aws_vpc_security_group_ingress_rule.operator_ssh[0].to_port == 22
    error_message = "The SSH fallback must admit only TCP 22 from the operator's single IPv4 address."
  }
}

run "rejects_broad_ssh" {
  command = plan

  variables {
    ssh_source_cidr = "0.0.0.0/0"
    ssh_key_name    = "operator"
  }

  expect_failures = [var.ssh_source_cidr]
}

run "requires_operator_access" {
  command = plan

  expect_failures = [aws_instance.staging]
}
